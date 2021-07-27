package com.bocit.serverroom.service;

import com.bocit.serverroom.domain.Appoint;
import java.util.List;

/**
 *  服务层
 * 
 * @author Yumin
 * @date 2019-05-14
 */
public interface IAppointService 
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
     * 删除信息
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteAppointByIds(String ids);

	/**
     * Approve/Reject appointment
	 * @param userName 
	 * @param actionOfficer 
     * 
     * @param ids, approve or reject status
     * @return 结果
     */
	public int processAppointByIds(String ids, String actionStatus, 
			String userName, Long actionOfficer);
	
}