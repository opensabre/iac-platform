package io.github.opensabre.iac.prompt.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.github.opensabre.iac.prompt.model.IacPrompt;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface IacPromptMapper extends BaseMapper<IacPrompt> { }
