package io.github.opensabre.iac.prompt.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.opensabre.iac.prompt.model.IacPromptVersion;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface IacPromptVersionMapper extends BaseMapper<IacPromptVersion> { }
