package io.github.opensabre.iac.skill.model;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import io.github.opensabre.persistence.entity.po.BasePo;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** Reusable Skill definition selected by Agent versions. */
@Data
@TableName("iac_skill")
@EqualsAndHashCode(callSuper = true)
public class IacSkill extends BasePo {
    private String name;
    private String code;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String description;
    private String instructions;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String inputSchemaJson;
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String outputSchemaJson;
    private String status;
    private Integer versionNo;
    private Boolean packaged;
}
