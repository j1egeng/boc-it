package com.bocit.quartz.task;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.bocit.quartz.service.ISysJobTaskService;

/**
 * 定时任务调度测试
 * 
 */
@Component("syncTask")
public class SyncTask
{
	
	@Autowired
	ISysJobTaskService jobTask;
	
    public void ryParams(String params)
    {
        System.out.println("执行有参方法：" + params);
    }

    public void ryNoParams()
    {
        System.out.println("执行无参方法 TEST");
    }
    
    public void syncCoreAccounts(String params)
    {
    	System.out.println("执行syncCoreAccounts with " + params);
    	jobTask.syncCoreAccounts(params);
    }
}
