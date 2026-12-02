package io.github.opensabre.iac.prompt.model;

import com.baomidou.mybatisplus.annotation.TableName;
import io.github.opensabre.persistence.entity.po.BasePo;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Immutable Prompt configuration snapshot used for audit and rollback. */
@Data
@TableName("iac_prompt_version")
@EqualsAndHashCode(callSuper = true)
public class IacPromptVersion extends BasePo {
    private String promptId;
    private Integer versionNo;
    private String name;
    private String code;
    private String description;
    private String content;
    private String status;
}
