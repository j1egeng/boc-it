package com.bocit.serverroom.mapper;

import com.bocit.serverroom.domain.OperLog;
import java.util.List;	

/**
 *  数据层
 * 
 * @author Yumin
 * @date 2019-05-14
 */
public interface OperLogMapper 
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
     * 删除
     * 
     * @param id ID
     * @return 结果
     */
	public int deleteOperLogById(Integer id);
	
	/**
     * 批量删除
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteOperLogByIds(String[] ids);
	
}