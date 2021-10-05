package com.bocit.opwt.mapper;

import com.bocit.opwt.domain.OpwtApp;
import com.bocit.opwt.domain.OpwtTaskDetail;
import java.util.List;	

/**
 *  数据层
 * 
 * @author Yumin
 * @date 2021-07-15
 */
public interface OpwtTaskDetailMapper 
{
	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
	public OpwtTaskDetail selectOpwtTaskDetailById(Integer id);

	/**
	 * 查询列表
	 *
	 * @param id ID
	 * @return 集合
	 */
	public List<OpwtTaskDetail> selectOpwtTaskDetailByTaskId(Integer id);


	/**
     * 查询列表
     * 
     * @param opwtTaskDetail 信息
     * @return 集合
     */
	public List<OpwtTaskDetail> selectOpwtTaskDetailList(OpwtTaskDetail opwtTaskDetail);
	
	/**
     * 新增
     * 
     * @param opwtTaskDetail 信息
     * @return 结果
     */
	public int insertOpwtTaskDetail(OpwtTaskDetail opwtTaskDetail);


	/**
     * 修改
     * 
     * @param opwtTaskDetail 信息
     * @return 结果
     */
	public int updateOpwtTaskDetail(OpwtTaskDetail opwtTaskDetail);
	
	/**
     * 删除
     * 
     * @param id ID
     * @return 结果
     */
	public int deleteOpwtTaskDetailById(Integer id);

	/**
     * 批量删除
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteOpwtTaskDetailByIds(String[] ids);
}