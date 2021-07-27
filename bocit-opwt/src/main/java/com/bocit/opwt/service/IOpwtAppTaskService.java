package com.bocit.opwt.service;

import com.bocit.opwt.domain.OpwtAppTask;
import com.bocit.opwt.domain.OpwtTaskDetail;
import com.bocit.opwt.entity.vo.OpwtAppTaskVo;

import java.util.List;

/**
 *  服务层
 * 
 * @author Yumin
 * @date 2021-07-15
 */
public interface IOpwtAppTaskService 
{
	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
	public OpwtAppTask selectOpwtAppTaskById(Integer id);
	
	/**
     * 查询列表
     * 
     * @param opwtAppTask 信息
     * @return 集合
     */
	public List<OpwtAppTask> selectOpwtAppTaskList(OpwtAppTask opwtAppTask);


	public List<OpwtAppTask> selectOpwtTaskDetailListByAppId(Integer id);

	/**
     * 新增
     * 
     * @param opwtAppTask 信息
     * @return 结果
     */
	public int insertOpwtAppTask(OpwtAppTask opwtAppTask);
	
	/**
     * 修改
     * 
     * @param opwtAppTask 信息
     * @return 结果
     */
	public int updateOpwtAppTask(OpwtAppTask opwtAppTask);
		
	/**
     * 删除信息
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteOpwtAppTaskByIds(String ids);

	/**
     * 查询信息
     * 
     * @param appId ID
     * @return 信息
     */
	public List<OpwtAppTaskVo> listOpwtAppTaskVoByAppId(Integer appId);
	
}