package com.bocit.serverroom.service;

import com.bocit.serverroom.domain.Visitor;
import java.util.List;

/**
 *  服务层
 * 
 * @author Yumin
 * @date 2019-05-14
 */
public interface IVisitorService 
{
	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
	public Visitor selectVisitorById(Integer id);
	
	/**
     * 查询列表
     * 
     * @param visitor 信息
     * @return 集合
     */
	public List<Visitor> selectVisitorList(Visitor visitor);
	
	/**
     * 新增
     * 
     * @param visitor 信息
     * @return 结果
     */
	public int insertVisitor(Visitor visitor);
	
	/**
     * 修改
     * 
     * @param visitor 信息
     * @return 结果
     */
	public int updateVisitor(Visitor visitor);
		
	/**
     * 删除信息
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteVisitorByIds(String ids);
	
}