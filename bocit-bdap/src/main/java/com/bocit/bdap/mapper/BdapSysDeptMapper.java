package com.bocit.bdap.mapper;


import com.bocit.bdap.domain.BdapSysDept;

import java.util.List;

/**
 *  数据层
 * 
 * @author Yumin
 * @date 2021-05-12
 */
public interface BdapSysDeptMapper
{
	/**
     * 查询信息
     * 
     * @param deptId ID
     * @return 信息
     */
	public BdapSysDept selectSysDeptById(Long deptId);
	
	/**
     * 查询列表
     * 
     * @param bdapSysDept 信息
     * @return 集合
     */
	public List<BdapSysDept> selectSysDeptList(BdapSysDept bdapSysDept);
	
	/**
     * 新增
     * 
     * @param bdapSysDept 信息
     * @return 结果
     */
	public int insertSysDept(BdapSysDept bdapSysDept);
	
	/**
     * 修改
     * 
     * @param bdapSysDept 信息
     * @return 结果
     */
	public int updateSysDept(BdapSysDept bdapSysDept);
	
	/**
     * 删除
     * 
     * @param deptId ID
     * @return 结果
     */
	public int deleteSysDeptById(Long deptId);
	
	/**
     * 批量删除
     * 
     * @param deptIds 需要删除的数据ID
     * @return 结果
     */
	public int deleteSysDeptByIds(String[] deptIds);
	
}