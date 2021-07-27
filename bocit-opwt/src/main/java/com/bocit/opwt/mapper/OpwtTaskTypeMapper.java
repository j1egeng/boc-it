package com.bocit.opwt.mapper;

import com.bocit.opwt.domain.OpwtTaskType;
import java.util.List;	

/**
 *  数据层
 * 
 * @author Yumin
 * @date 2021-07-15
 */
public interface OpwtTaskTypeMapper 
{
	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
	public OpwtTaskType selectOpwtTaskTypeById(Integer id);
	
	/**
     * 查询列表
     * 
     * @param opwtTaskType 信息
     * @return 集合
     */
	public List<OpwtTaskType> selectOpwtTaskTypeList(OpwtTaskType opwtTaskType);
	
	/**
     * 新增
     * 
     * @param opwtTaskType 信息
     * @return 结果
     */
	public int insertOpwtTaskType(OpwtTaskType opwtTaskType);
	
	/**
     * 修改
     * 
     * @param opwtTaskType 信息
     * @return 结果
     */
	public int updateOpwtTaskType(OpwtTaskType opwtTaskType);
	
	/**
     * 删除
     * 
     * @param id ID
     * @return 结果
     */
	public int deleteOpwtTaskTypeById(Integer id);
	
	/**
     * 批量删除
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteOpwtTaskTypeByIds(String[] ids);
	
}