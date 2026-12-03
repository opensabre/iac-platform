package io.github.opensabre.iac.skill;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import io.github.opensabre.iac.governance.IacException;
import io.github.opensabre.iac.skill.dao.IacSkillMapper;
import io.github.opensabre.iac.skill.dao.IacSkillVersionMapper;
import io.github.opensabre.iac.skill.model.IacSkill;
import io.github.opensabre.iac.skill.model.IacSkillVersion;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/** Manages versioned Agent Skill packages. */
@Service
public class IacSkillService {
    private final IacSkillMapper mapper;
    private final IacSkillVersionMapper versionMapper;

    public IacSkillService(IacSkillMapper mapper, IacSkillVersionMapper versionMapper) {
        this.mapper = mapper;
        this.versionMapper = versionMapper;
    }

    public List<IacSkill> list() {
        return mapper.selectList(Wrappers.<IacSkill>lambdaQuery().eq(IacSkill::getPackaged, true)
                .orderByAsc(IacSkill::getStatus).orderByDesc(IacSkill::getCreatedTime));
    }

    public PackageDetail preview(byte[] zip) {
        var contents = SkillArchive.read(zip);
        var existing = mapper.selectOne(Wrappers.<IacSkill>lambdaQuery().eq(IacSkill::getCode, contents.name()));
        return detail(contents, existing == null ? 1 : existing.getVersionNo() + 1);
    }

    @Transactional
    public PackageDetail importPackage(byte[] zip) {
        var contents = SkillArchive.read(zip);
        var skill = mapper.selectOne(Wrappers.<IacSkill>lambdaQuery()
                .eq(IacSkill::getCode, contents.name()).last("FOR UPDATE"));
        boolean creating = skill == null;
        if (creating) {
            skill = new IacSkill();
            skill.setStatus("ENABLED");
            skill.setVersionNo(0);
        }
        applyPackage(skill, contents);
        if (creating) {
            try {
                mapper.insert(skill);
            } catch (DuplicateKeyException exception) {
                throw IacException.invalidState("同名 Skill 正在导入，请重试");
            }
        } else {
            mapper.updateById(skill);
        }
        snapshot(skill, zip);
        return detail(contents, skill.getVersionNo());
    }

    @Transactional
    public IacSkill setEnabled(String id, boolean enabled) {
        IacSkill skill = require(id, true);
        String status = enabled ? "ENABLED" : "DISABLED";
        if (!status.equals(skill.getStatus())) {
            skill.setStatus(status);
            mapper.updateById(skill);
        }
        return skill;
    }

    public List<IacSkillVersion> versions(String id) {
        require(id, false);
        return versionMapper.selectList(Wrappers.<IacSkillVersion>lambdaQuery()
                .eq(IacSkillVersion::getSkillId, id).isNotNull(IacSkillVersion::getPackageZip)
                .orderByDesc(IacSkillVersion::getVersionNo));
    }

    public PackageDetail versionDetail(String id, int versionNo) {
        return detail(SkillArchive.read(requireArchive(id, versionNo)), versionNo);
    }

    @Transactional
    public IacSkill rollback(String id, int versionNo) {
        IacSkill skill = require(id, true);
        byte[] zip = requireArchive(id, versionNo);
        applyPackage(skill, SkillArchive.read(zip));
        mapper.updateById(skill);
        snapshot(skill, zip);
        return skill;
    }

    private byte[] requireArchive(String id, int versionNo) {
        IacSkillVersion version = versionMapper.selectPackageVersion(id, versionNo);
        if (version == null || version.getPackageZip() == null) {
            throw IacException.notFound("Skill 版本不存在：" + versionNo);
        }
        return version.getPackageZip();
    }

    private static void applyPackage(IacSkill skill, SkillArchive.Contents contents) {
        skill.setPackaged(true);
        skill.setName(contents.name());
        skill.setCode(contents.name());
        skill.setDescription(contents.description());
        skill.setInstructions(contents.instructions());
        skill.setInputSchemaJson(null);
        skill.setOutputSchemaJson(null);
        skill.setVersionNo(skill.getVersionNo() + 1);
    }

    private void snapshot(IacSkill skill, byte[] zip) {
        var version = new IacSkillVersion();
        version.setSkillId(skill.getId());
        version.setVersionNo(skill.getVersionNo());
        version.setName(skill.getName());
        version.setCode(skill.getCode());
        version.setDescription(skill.getDescription());
        version.setInstructions(skill.getInstructions());
        version.setStatus(skill.getStatus());
        version.setPackageZip(zip);
        versionMapper.insert(version);
    }

    private IacSkill require(String id, boolean lock) {
        var query = Wrappers.<IacSkill>lambdaQuery().eq(IacSkill::getId, id).eq(IacSkill::getPackaged, true);
        if (lock) query.last("FOR UPDATE");
        IacSkill skill = mapper.selectOne(query);
        if (skill == null) throw IacException.notFound("Skill 不存在：" + id);
        return skill;
    }

    private static PackageDetail detail(SkillArchive.Contents contents, int versionNo) {
        var files = contents.files().stream()
                .map(entry -> new PackageEntry(entry.path(), entry.size(), entry.directory(), entry.text(), entry.previewStatus())).toList();
        return new PackageDetail(contents.name(), contents.description(), contents.metadata(),
                contents.skillMarkdown(), files, versionNo);
    }

    public record PackageDetail(String name, String description, Map<String, Object> metadata,
                                String skillMarkdown, List<PackageEntry> files, int versionNo) {}

    public record PackageEntry(String path, long size, boolean directory, String text, String previewStatus) {}
}
