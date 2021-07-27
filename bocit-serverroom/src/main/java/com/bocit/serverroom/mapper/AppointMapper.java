package com.bocit.serverroom.mapper;

import com.bocit.serverroom.domain.Appoint;
import java.util.List;
import java.util.Map;	

/**
 *  数据层
 * 
 * @author Yumin
 * @date 2019-05-14
 */
public interface AppointMapper 
{
	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
	public Appoint selectAppointById(Integer id);
	
	/**
     * 查询列表
     * 
     * @param appoint 信息
     * @return 集合
     */
	public List<Appoint> selectAppointList(Appoint appoint);
	
	/**
     * 新增
     * 
     * @param appoint 信息
     * @return 结果
     */
	public int insertAppoint(Appoint appoint);
	
	/**
     * 修改
     * 
     * @param appoint 信息
     * @return 结果
     */
	public int updateAppoint(Appoint appoint);
	
	/**
     * 删除
     * 
     * @param id ID
     * @return 结果
     */
	public int deleteAppointById(Integer id);
	
	/**
     * 批量删除
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteAppointByIds(String[] ids);

	/**
     * Approve/Reject appointment
     * 
     * @param ids, approve or reject status
     * @return 结果
     */
	public int processAppointByIds(Appoint appoint);
	
}