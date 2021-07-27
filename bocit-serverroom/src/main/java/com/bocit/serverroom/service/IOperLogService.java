package com.bocit.serverroom.service;

import com.bocit.serverroom.domain.OperLog;
import java.util.List;

/**
 *  服务层
 * 
 * @author Yumin
 * @date 2019-05-14
 */
public interface IOperLogService 
{
	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
	public OperLog selectOperLogById(Integer id);
	
	/**
     * 查询列表
     * 
     * @param operLog 信息
     * @return 集合
     */
	public List<OperLog> selectOperLogList(OperLog operLog);
	
	/**
     * 新增
     * 
     * @param operLog 信息
     * @return 结果
     */
	public int insertOperLog(OperLog operLog);
	
	/**
     * 修改
     * 
     * @param operLog 信息
     * @return 结果
     */
	public int updateOperLog(OperLog operLog);
		
	/**
     * 删除信息
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteOperLogByIds(String ids);
	
}