package com.taskhub.ai.worklog;

import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan(basePackageClasses = WorkLogDraftMapper.class, annotationClass = Mapper.class)
class WorkLogDraftConfiguration {}
