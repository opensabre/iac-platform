package io.github.opensabre.iac.skill;

import io.github.opensabre.iac.governance.IacException;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipFile;

final class SkillArchive {
    static final int MAX_UPLOAD = 1024 * 1024;
    private static final int MAX_EXPANDED = 8 * 1024 * 1024;
    private static final int MAX_FILE_PREVIEW = 128 * 1024;
    private static final int MAX_PACKAGE_PREVIEW = 512 * 1024;
    private static final int MAX_ENTRIES = 512;
    private static final Pattern NAME = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
    private static final Pattern FRONTMATTER = Pattern.compile("\\A---[ \\t]*\\n(.*?)\\n---[ \\t]*(?:\\n|\\z)(.*)\\z", Pattern.DOTALL);

    record Entry(String path, long size, boolean directory, String text, String previewStatus) {}
    record Contents(String name, String description, Map<String, Object> metadata,
                    String skillMarkdown, String instructions, List<Entry> files) {}

    private SkillArchive() {}

    static Contents read(byte[] zip) {
        if (zip.length == 0 || zip.length > MAX_UPLOAD) throw invalid("ZIP 大小必须在 1 MiB 以内");
        var paths = new HashMap<String, Boolean>();
        var entries = new ArrayList<Entry>();
        String root = null;
        String markdown = null;
        int expanded = 0;
        int previewBytes = 0;
        try {
            Path archive = Files.createTempFile("iac-skill-", ".zip");
            try {
                Files.write(archive, zip);
                try (var file = new ZipFile(archive.toFile())) {
                    if (file.size() > MAX_ENTRIES) throw invalid("ZIP 条目数超过 " + MAX_ENTRIES);
                    byte[] buffer = new byte[8192];
                    var items = file.entries();
                    while (items.hasMoreElements()) {
                        var entry = items.nextElement();
                        boolean directory = entry.isDirectory();
                        String path = directory ? entry.getName().substring(0, entry.getName().length() - 1) : entry.getName();
                        validatePath(path);
                        int slash = path.indexOf('/');
                        String currentRoot = slash < 0 ? path : path.substring(0, slash);
                        if (root == null) root = currentRoot;
                        if (!root.equals(currentRoot) || (slash < 0 && !directory)) throw invalid("ZIP 必须包含一个 Skill 根目录");
                        if (paths.putIfAbsent(path, directory) != null) throw invalid("ZIP 包含重复路径");
                        String relative = slash < 0 ? "" : path.substring(slash + 1);
                        boolean skillFile = !directory && relative.equals("SKILL.md");
                        boolean capture = skillFile || (!directory && entry.getSize() <= MAX_FILE_PREVIEW
                                && entry.getSize() <= MAX_PACKAGE_PREVIEW - previewBytes);
                        var content = capture ? new ByteArrayOutputStream() : null;
                        int size = 0;
                        var crc = new CRC32();
                        try (var stream = file.getInputStream(entry)) {
                            int count;
                            while ((count = stream.read(buffer)) != -1) {
                                expanded += count;
                                size += count;
                                if (expanded > MAX_EXPANDED || (skillFile && size > 128 * 1024)) {
                                    throw invalid("ZIP 解压后的内容超出大小限制");
                                }
                                crc.update(buffer, 0, count);
                                if (content != null && size <= MAX_FILE_PREVIEW) content.write(buffer, 0, count);
                            }
                        }
                        if (size != entry.getSize() || crc.getValue() != entry.getCrc()) throw invalid("ZIP 条目内容损坏");
                        if (directory && size != 0) throw invalid("ZIP 目录条目包含文件内容");
                        String text = null;
                        String status = null;
                        if (skillFile) {
                            markdown = decode(content.toByteArray());
                        } else if (!directory) {
                            if (content == null) {
                                status = size > MAX_FILE_PREVIEW ? "TOO_LARGE" : "PACKAGE_LIMIT";
                            } else {
                                text = previewText(content.toByteArray());
                                if (text == null) status = "BINARY";
                                else previewBytes += size;
                            }
                        }
                        if (slash >= 0) entries.add(new Entry(relative, size, directory, text, status));
                    }
                }
            } finally {
                Files.deleteIfExists(archive);
            }
        } catch (IOException | IllegalArgumentException exception) {
            throw IacException.invalidArgument("无法读取 ZIP 或 SKILL.md", exception);
        }
        for (String path : paths.keySet()) {
            for (int slash = path.indexOf('/'); slash >= 0; slash = path.indexOf('/', slash + 1)) {
                if (Boolean.FALSE.equals(paths.get(path.substring(0, slash)))) throw invalid("ZIP 文件路径与目录冲突");
            }
        }
        if (markdown == null) throw invalid("Skill 根目录缺少 SKILL.md");
        return parse(root, markdown, entries);
    }

    private static String decode(byte[] bytes) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }

    private static String previewText(byte[] bytes) {
        try {
            String text = decode(bytes);
            return text.codePoints().anyMatch(c -> Character.isISOControl(c)
                    && c != '\t' && c != '\r' && c != '\n' && c != '\f') ? null : text;
        } catch (CharacterCodingException exception) {
            return null;
        }
    }

    private static void validatePath(String path) {
        if (path.length() > 512 || path.contains("\\") || path.contains(":") || path.chars().anyMatch(Character::isISOControl)) {
            throw invalid("ZIP 包含无效路径");
        }
        for (String part : path.split("/", -1)) {
            if (part.isBlank() || part.equals(".") || part.equals("..")) throw invalid("ZIP 包含无效路径");
        }
    }

    private static Contents parse(String root, String markdown, List<Entry> entries) {
        String normalized = markdown.replace("\r\n", "\n").replace('\r', '\n');
        if (normalized.startsWith("\uFEFF")) normalized = normalized.substring(1);
        var match = FRONTMATTER.matcher(normalized);
        if (!match.matches()) throw invalid("SKILL.md 缺少 YAML frontmatter");
        var options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setNestingDepthLimit(8);
        Object document;
        try {
            document = new Yaml(new SafeConstructor(options)).load(match.group(1));
        } catch (RuntimeException exception) {
            throw IacException.invalidArgument("SKILL.md frontmatter 不是有效的 YAML", exception);
        }
        if (!(document instanceof Map<?, ?> fields)) throw invalid("SKILL.md frontmatter 必须为键值映射");
        if (!(fields.get("name") instanceof String name) || name.length() > 64
                || !NAME.matcher(name).matches() || !name.equals(root)) {
            throw invalid("SKILL.md 的 name 必须是与根目录一致的小写字母、数字或连字符名称");
        }
        if (!(fields.get("description") instanceof String description)
                || description.isBlank() || description.codePointCount(0, description.length()) > 1024) {
            throw invalid("SKILL.md 的 description 必须为 1 到 1024 字符");
        }
        var metadata = new LinkedHashMap<String, Object>();
        for (var field : fields.entrySet()) {
            if (!(field.getKey() instanceof String key)) throw invalid("SKILL.md frontmatter 的字段名必须是字符串");
            if (field.getValue() instanceof String value) {
                if (key.equals("metadata") || (key.equals("compatibility") && (value.isBlank() || value.length() > 500))) {
                    throw invalid("SKILL.md frontmatter 字段无效：" + key);
                }
                metadata.put(key, value);
            } else if (key.equals("metadata") && field.getValue() instanceof Map<?, ?> values) {
                var custom = new LinkedHashMap<String, String>();
                values.forEach((customKey, customValue) -> {
                    if (!(customKey instanceof String textKey) || !(customValue instanceof String textValue)) {
                        throw invalid("SKILL.md metadata 的键和值必须是字符串");
                    }
                    custom.put(textKey, textValue);
                });
                metadata.put(key, custom);
            } else {
                throw invalid("SKILL.md frontmatter 字段无效：" + key);
            }
        }
        String instructions = match.group(2).strip();
        if (instructions.isBlank() || instructions.length() > 16000) throw invalid("Skill 指令必须为 1 到 16000 字符");
        return new Contents(name, description, metadata, markdown, instructions, List.copyOf(entries));
    }

    private static IacException invalid(String message) {
        return IacException.invalidArgument(message);
    }
}
