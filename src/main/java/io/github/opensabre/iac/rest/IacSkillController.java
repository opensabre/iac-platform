package io.github.opensabre.iac.rest;

import io.github.opensabre.boot.annotations.ResourcePermission;
import io.github.opensabre.governance.audit.annotations.Audit;
import io.github.opensabre.governance.audit.annotations.OperationType;
import io.github.opensabre.governance.ratelimit.annotations.RateLimit;
import io.github.opensabre.iac.skill.IacSkillService;
import io.github.opensabre.iac.skill.model.IacSkill;
import io.github.opensabre.iac.skill.model.IacSkillVersion;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import io.github.opensabre.iac.governance.IacException;
import java.io.IOException;

import java.util.List;

/** HTTP management API for reusable IAC Skills. */
@RestController
@RequestMapping("/api/iac/agent-assets/skills")
public class IacSkillController {
    private final IacSkillService service;
    public IacSkillController(IacSkillService service) { this.service = service; }

    @GetMapping
    @ResourcePermission(code = "iac:skill:list", name = "查看 Skill", type = "iac", description = "查询 Agent Skill 资产")
    public List<IacSkill> list() { return service.list(); }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResourcePermission(code = "iac:skill:create", name = "导入 Skill", type = "iac", description = "预览或导入 Agent Skill ZIP")
    @Audit(operationType = OperationType.CREATE, description = "预览或导入 IAC Skill", module = "IAC_SKILL", request = false)
    @RateLimit(sceneCode = "iac-skill-create", maxCount = 20, period = 60)
    public IacSkillService.PackageDetail create(@RequestParam("file") MultipartFile file,
                                               @RequestParam(name = "preview", defaultValue = "false") boolean preview) {
        try {
            byte[] zip = file.getBytes();
            return preview ? service.preview(zip) : service.importPackage(zip);
        } catch (IOException exception) {
            throw IacException.invalidArgument("无法读取上传的 Skill ZIP", exception);
        }
    }

    @PostMapping("/{id}/enable")
    @ResourcePermission(code = "iac:skill:enable", name = "管理 Skill", type = "iac", description = "启用 Agent Skill 资产")
    @Audit(operationType = OperationType.UPDATE, description = "启用 IAC Skill", module = "IAC_SKILL")
    public IacSkill enable(@PathVariable String id) { return service.setEnabled(id, true); }

    @PostMapping("/{id}/disable")
    @ResourcePermission(code = "iac:skill:disable", name = "管理 Skill", type = "iac", description = "停用 Agent Skill 资产")
    @Audit(operationType = OperationType.UPDATE, description = "停用 IAC Skill", module = "IAC_SKILL")
    public IacSkill disable(@PathVariable String id) { return service.setEnabled(id, false); }

    @GetMapping("/{id}/versions")
    @ResourcePermission(code = "iac:skill:versions", name = "查看 Skill 版本", type = "iac", description = "查询 Skill 历史版本")
    public List<IacSkillVersion> versions(@PathVariable String id) { return service.versions(id); }

    @GetMapping("/{id}/versions/{versionNo}")
    @ResourcePermission(code = "iac:skill:version-detail", name = "查看 Skill 版本详情", type = "iac", description = "查看 Skill 目录及 SKILL.md")
    public IacSkillService.PackageDetail versionDetail(@PathVariable String id, @PathVariable int versionNo) {
        return service.versionDetail(id, versionNo);
    }

    @PostMapping("/{id}/versions/{versionNo}/rollback")
    @ResourcePermission(code = "iac:skill:rollback", name = "管理 Skill", type = "iac", description = "回滚 Skill 历史版本")
    @Audit(operationType = OperationType.UPDATE, description = "回滚 IAC Skill", module = "IAC_SKILL")
    public IacSkill rollback(@PathVariable String id, @PathVariable int versionNo) { return service.rollback(id, versionNo); }

}
