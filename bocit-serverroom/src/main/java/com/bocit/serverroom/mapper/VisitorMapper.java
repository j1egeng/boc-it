package com.bocit.serverroom.mapper;

import com.bocit.serverroom.domain.Appoint;
import com.bocit.serverroom.domain.Visitor;
import java.util.List;	

/**
 *  数据层
 * 
 * @author Yumin
 * @date 2019-05-14
 */
public interface VisitorMapper 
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
     * 删除
     * 
     * @param id ID
     * @return 结果
     */
	public int deleteVisitorById(Integer id);
	
	/**
     * 批量删除
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteVisitorByIds(String[] ids);

	/**
    * 批量新增Visitor信息
    * 
    * @param list visitor列表
    * @return 结果
    */
	public void batchAppointVisitor(List<Visitor> list);

	/**
	    * batch update the visitor information by appointment ID 
	    * 
	    * @param visitor
	    * @return result
	    */
	public void updateVisitorByAppointId(Visitor visitor);
	
}