package com.bocit.opwt.service;

import com.bocit.opwt.domain.OpwtTaskDetail;
import com.bocit.opwt.domain.OpwtTaskType;
import java.util.List;

/**
 *  服务层
 * 
 * @author Yumin
 * @date 2021-07-15
 */
public interface IOpwtTaskTypeService 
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
     * 删除信息
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteOpwtTaskTypeByIds(String ids);
	
}