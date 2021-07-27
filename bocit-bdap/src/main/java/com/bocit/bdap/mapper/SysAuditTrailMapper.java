package com.bocit.bdap.mapper;

import java.util.List;

import com.bocit.bdap.domain.SysAuditTrail;	

/**
 *  数据层
 * 
 * @author Yumin
 * @date 2021-04-23
 */
public interface SysAuditTrailMapper 
{
	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
	public SysAuditTrail selectSysAuditTrailById(Integer id);
	
	/**
     * 查询列表
     * 
     * @param sysAuditTrail 信息
     * @return 集合
     */
	public List<SysAuditTrail> selectSysAuditTrailList(SysAuditTrail sysAuditTrail);
	
	/**
     * 新增
     * 
     * @param sysAuditTrail 信息
     * @return 结果
     */
	public int insertSysAuditTrail(SysAuditTrail sysAuditTrail);
	
	/**
     * 修改
     * 
     * @param sysAuditTrail 信息
     * @return 结果
     */
	public int updateSysAuditTrail(SysAuditTrail sysAuditTrail);
	
	/**
     * 删除
     * 
     * @param id ID
     * @return 结果
     */
	public int deleteSysAuditTrailById(Integer id);
	
	/**
     * 批量删除
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteSysAuditTrailByIds(String[] ids);
	
}