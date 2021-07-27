package com.bocit.bdap.mapper;

import java.util.List;
import java.util.Map;

import com.bocit.bdap.domain.BdapForm;
import com.bocit.system.domain.SysMenu;	

/**
 *  数据层
 * 
 * @author Yumin
 * @date 2021-04-23
 */
public interface BdapFormMapper 
{
	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
	public BdapForm selectBdapFormById(Long id);
	
	/**
     * 查询列表
     * 
     * @param bdapForm 信息
     * @return 集合
     */
	public List<BdapForm> selectBdapFormList(BdapForm bdapForm);
	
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
     * 删除
     * 
     * @param id ID
     * @return 结果
     */
	public int deleteBdapFormById(Integer id);
	
	/**
     * 批量删除
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteBdapFormByIds(String[] ids);
	
    /**
     * 查询系统所有菜单（含按钮）
     * 
     * @return 菜单列表
     */
    public List<BdapForm> selectBdapFormAll();
    
    /**
     * 查询系统正常显示菜单（不含按钮）
     * 
     * @return 菜单列表
     */
    public List<BdapForm> selectBdapFormNormalAll();
    
    /**
     * 根据角色ID查询菜单
     * 
     * @param roleId 角色ID
     * @return 菜单列表
     */
    public List<String> selectBdapFormTree(Long roleId);

    /**
     * 查询表单名称
     * 
     * @return 表单名称列表
     */
	public List<Map<Long, String>> listBdapFormName();
	
}