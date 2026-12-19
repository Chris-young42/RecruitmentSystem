package cn.resumei.repository;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@TableName("rule_version")
class RuleVersion {
  @TableId(type = IdType.AUTO)
  public Long id;

  public String weights;
}

@Mapper
interface RuleMapper extends BaseMapper<RuleVersion> {}
