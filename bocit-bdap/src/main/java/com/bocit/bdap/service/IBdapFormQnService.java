package com.bocit.bdap.service;

import java.util.List;

import com.bocit.bdap.domain.BdapFormQn;

/**
 *  服务层
 * 
 * @author Yumin
 * @date 2021-04-23
 */
public interface IBdapFormQnService 
{
	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
	public BdapFormQn selectBdapFormQnById(Long id);


	public List<BdapFormQn> selectBdapFormQnBySecId(Long id);

	/**
     * 查询列表
     * 
     * @param bdapFormQn 信息
     * @return 集合
     */
	public List<BdapFormQn> selectBdapFormQnList(BdapFormQn bdapFormQn);
	
	/**
     * 新增
     * 
     * @param bdapFormQn 信息
     * @return 结果
     */
	public int insertBdapFormQn(BdapFormQn bdapFormQn);
	
	/**
     * 修改
     * 
     * @param bdapFormQn 信息
     * @return 结果
     */
	public int updateBdapFormQn(BdapFormQn bdapFormQn);
		
	/**
     * 删除信息
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteBdapFormQnByIds(String ids);
	
	/**
     * 查询列表
     * 
     * @param formId
     * @return 集合
     */
	public List<BdapFormQn> listBdapFormQnByFormId(Long formId);
	
}