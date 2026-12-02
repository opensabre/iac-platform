package io.github.opensabre.iac.prompt.model;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import io.github.opensabre.persistence.entity.po.BasePo;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Reusable Prompt definition selected by Agent versions. */
@Data
@TableName("iac_prompt")
@EqualsAndHashCode(callSuper = true)
public class IacPrompt extends BasePo {
    private String name;
    private String code;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String description;
    private String content;
    private String status;
    private Integer versionNo;
}
