package com.bocit.bdap.mapper;

import java.util.List;

import com.bocit.bdap.domain.BdapSysUser;

/**
 *  数据层
 * 
 * @author Yumin
 * @date 2021-04-26
 */
public interface BdapUserMapper
{
	/**
     * 查询信息
     * 
     * @param userId ID
     * @return 信息
     */
	public BdapSysUser selectSysUserById(Long userId);
	
	/**
     * 查询列表
     * 
     * @param bdapSysUser 信息
     * @return 集合
     */
	public List<BdapSysUser> selectSysUserList(BdapSysUser bdapSysUser);
	
	/**
     * 新增
     * 
     * @param bdapSysUser 信息
     * @return 结果
     */
	public int insertSysUser(BdapSysUser bdapSysUser);
	
	/**
     * 修改
     * 
     * @param bdapSysUser 信息
     * @return 结果
     */
	public int updateSysUser(BdapSysUser bdapSysUser);
	
	/**
     * 删除
     * 
     * @param userId ID
     * @return 结果
     */
	public int deleteSysUserById(Long userId);
	
	/**
     * 批量删除
     * 
     * @param userIds 需要删除的数据ID
     * @return 结果
     */
	public int deleteSysUserByIds(String[] userIds);
	
}