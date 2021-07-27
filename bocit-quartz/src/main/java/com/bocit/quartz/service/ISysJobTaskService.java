package com.bocit.quartz.service;

import java.util.List;
import org.quartz.SchedulerException;

import com.bocit.common.exception.job.TaskException;
import com.bocit.quartz.domain.SysJob;

/**
 * 定时任务调度信息信息 服务层
 * 
 * @author ruoyi
 */
public interface ISysJobTaskService
{
    /**
     * 获取LDAP user accounts by dept
     * 
     * @param depts 部门信息
     */
	public void syncCoreAccounts(String depts);
}
