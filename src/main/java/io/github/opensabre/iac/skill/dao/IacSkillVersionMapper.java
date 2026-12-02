package io.github.opensabre.iac.skill.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.opensabre.iac.skill.model.IacSkillVersion;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.type.ByteArrayTypeHandler;

@Mapper
public interface IacSkillVersionMapper extends BaseMapper<IacSkillVersion> {
    @Select("SELECT package_zip FROM iac_skill_version WHERE skill_id = #{skillId} AND version_no = #{versionNo}")
    @Results(@Result(column = "package_zip", property = "packageZip", typeHandler = ByteArrayTypeHandler.class))
    IacSkillVersion selectPackageVersion(@Param("skillId") String skillId, @Param("versionNo") int versionNo);
}
