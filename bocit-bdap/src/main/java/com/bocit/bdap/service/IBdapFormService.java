package com.bocit.bdap.service;

import java.util.List;
import java.util.Map;

import com.bocit.bdap.domain.BdapForm;
import com.bocit.common.core.domain.Ztree;

/**
 *  服务层
 * 
 * @author Yumin
 * @date 2021-04-23
 */
public interface IBdapFormService 
{
	/**
     * 查询信息
     * 
     * @param long1 ID
     * @return 信息
     */
	public BdapForm selectBdapFormById(Long long1);
	
	/**
     * 查询列表
     * 
     * @param bdapForm 信息
     * @return 集合
     */
	public List<BdapForm> selectBdapFormList(BdapForm bdapForm);
	
	/**
     * 查询全部表单
     * 
     * @param bdapForm 信息
     * @return 集合
     */
	public List<BdapForm> selectBdapFormAll();
	
	/**
     * 新增
     * 
     * @param bdapForm 信息
     * @return 结果
     */
	public int insertBdapForm(BdapForm bdapForm);
	
	/**
     * 修改
     * 
     * @param bdapForm 信息
     * @return 结果
     */
	public int updateBdapForm(BdapForm bdapForm);
		
	/**
     * 删除信息
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteBdapFormByIds(String ids);
	
	/**
     * 查询所有菜单信息
     * 
     * @return 表单列表
     */
    public List<Ztree> formTreeData();

    /**
     * 查询所有表单名称
     * 
     * @return 表单名称列表
     */
	public List<Map<Long, String>> listBdapFormName();
	
}