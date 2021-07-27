package com.bocit.opwt.mapper;

import com.bocit.opwt.domain.OpwtAppTask;
import com.bocit.opwt.domain.OpwtTaskDetail;
import com.bocit.opwt.entity.vo.OpwtAppTaskVo;

import java.util.List;	

/**
 *  数据层
 * 
 * @author Yumin
 * @date 2021-07-15
 */
public interface OpwtAppTaskMapper 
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
     * 删除
     * 
     * @param id ID
     * @return 结果
     */
	public int deleteOpwtAppTaskById(Integer id);
	
	/**
     * 批量删除
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteOpwtAppTaskByIds(String[] ids);
	
	/**
     * 查询信息
     * 
     * @param appId ID
     * @return 信息
     */
	public List<OpwtAppTaskVo> listOpwtAppTaskVoByAppId(Integer appId);

}