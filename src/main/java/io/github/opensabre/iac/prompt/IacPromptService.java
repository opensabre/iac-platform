package io.github.opensabre.iac.prompt;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import io.github.opensabre.iac.governance.IacException;
import io.github.opensabre.iac.prompt.dao.IacPromptMapper;
import io.github.opensabre.iac.prompt.dao.IacPromptVersionMapper;
import io.github.opensabre.iac.prompt.model.IacPrompt;
import io.github.opensabre.iac.prompt.model.IacPromptVersion;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Maintains reusable system prompts and immutable revision history. */
@Service
@RequiredArgsConstructor
public class IacPromptService {
    private final IacPromptMapper prompts;
    private final IacPromptVersionMapper history;

    /** Lists reusable prompts for management and selection in agent drafts. */
    public List<IacPrompt> list() {
        return prompts.selectList(Wrappers.<IacPrompt>lambdaQuery()
                .orderByAsc(IacPrompt::getStatus).orderByDesc(IacPrompt::getCreatedTime).orderByAsc(IacPrompt::getId));
    }

    /** Creates an enabled prompt and its first revision. */
    @Transactional
    public IacPrompt create(String code, String name, String description, String content) {
        if (code == null || !code.matches("[A-Z][A-Z0-9_]{1,63}")) {
            throw IacException.invalidArgument("编码须以大写字母开头，共 2–64 位，仅允许大写字母、数字和下划线");
        }
        IacPrompt prompt = new IacPrompt();
        apply(prompt, name, description, content);
        prompt.setCode(code);
        prompt.setStatus("ENABLED");
        prompt.setVersionNo(1);
        try {
            prompts.insert(prompt);
        } catch (DuplicateKeyException duplicate) {
            throw IacException.invalidState("提示词编码已存在: " + code);
        }
        snapshot(prompt);
        return prompt;
    }

    /** Saves a new revision after confirming that the draft is based on the current version. */
    @Transactional
    public IacPrompt update(String id, Integer expectedVersion, String name, String description, String content) {
        IacPrompt prompt = lock(id, expectedVersion);
        apply(prompt, name, description, content);
        return saveRevision(prompt);
    }

    /** Changes availability for future selections while preserving agent snapshots. */
    @Transactional
    public IacPrompt setEnabled(String id, Integer expectedVersion, boolean enabled) {
        IacPrompt prompt = lock(id, expectedVersion);
        String status = enabled ? "ENABLED" : "DISABLED";
        if (status.equals(prompt.getStatus())) return prompt;
        prompt.setStatus(status);
        return saveRevision(prompt);
    }

    /** Returns the recorded revisions in descending order. */
    public List<IacPromptVersion> versions(String id) {
        require(prompts.selectById(id));
        return history.selectList(Wrappers.<IacPromptVersion>lambdaQuery()
                .eq(IacPromptVersion::getPromptId, id).orderByDesc(IacPromptVersion::getVersionNo));
    }

    /** Restores historical content as a new revision while retaining current availability. */
    @Transactional
    public IacPrompt restore(String id, Integer expectedVersion, int versionNo) {
        IacPrompt prompt = lock(id, expectedVersion);
        IacPromptVersion old = history.selectOne(Wrappers.<IacPromptVersion>lambdaQuery()
                .eq(IacPromptVersion::getPromptId, id).eq(IacPromptVersion::getVersionNo, versionNo));
        if (old == null) throw IacException.notFound("提示词版本不存在");
        apply(prompt, old.getName(), old.getDescription(), old.getContent());
        return saveRevision(prompt);
    }

    private IacPrompt lock(String id, Integer expectedVersion) {
        if (expectedVersion == null || expectedVersion < 1) {
            throw IacException.invalidArgument("必须提供当前提示词版本");
        }
        IacPrompt prompt = require(prompts.selectOne(Wrappers.<IacPrompt>lambdaQuery()
                .eq(IacPrompt::getId, id).last("FOR UPDATE")));
        if (!expectedVersion.equals(prompt.getVersionNo())) {
            throw IacException.invalidState("提示词版本已更新，请刷新后重试");
        }
        return prompt;
    }

    private IacPrompt saveRevision(IacPrompt prompt) {
        prompt.setVersionNo(prompt.getVersionNo() + 1);
        prompts.updateById(prompt);
        snapshot(prompt);
        return prompt;
    }

    private void snapshot(IacPrompt prompt) {
        IacPromptVersion version = new IacPromptVersion();
        version.setPromptId(prompt.getId());
        version.setVersionNo(prompt.getVersionNo());
        version.setName(prompt.getName());
        version.setCode(prompt.getCode());
        version.setDescription(prompt.getDescription());
        version.setContent(prompt.getContent());
        version.setStatus(prompt.getStatus());
        history.insert(version);
    }

    private static IacPrompt require(IacPrompt prompt) {
        if (prompt == null) throw IacException.notFound("提示词不存在");
        return prompt;
    }

    private static void apply(IacPrompt prompt, String name, String description, String content) {
        if (name == null || name.isBlank() || name.trim().length() > 128) {
            throw IacException.invalidArgument("提示词名称须为 1–128 字符");
        }
        if (content == null || content.isBlank() || content.length() > 8000) {
            throw IacException.invalidArgument("提示词正文不能为空，且不能超过 8000 字符");
        }
        if (description != null && description.length() > 500) {
            throw IacException.invalidArgument("提示词说明不能超过 500 字符");
        }
        prompt.setName(name.trim());
        prompt.setDescription(description == null || description.isBlank() ? null : description.trim());
        prompt.setContent(content);
    }
}
