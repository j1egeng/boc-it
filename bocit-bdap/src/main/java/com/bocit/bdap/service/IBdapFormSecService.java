package com.bocit.bdap.service;

import java.util.List;
import java.util.Map;

import com.bocit.bdap.domain.BdapFormSec;
import com.bocit.bdap.entity.vo.BdapFormSecNameVo;

/**
 *  服务层
 * 
 * @author Yumin
 * @date 2021-04-23
 */
public interface IBdapFormSecService 
{
	/**
     * 查询信息
     * 
     * @param formSecId ID
     * @return 信息
     */
	public BdapFormSec selectBdapFormSecById(Long formSecId);



	public List<BdapFormSec> selectBdapFormSecByFormId(Long id);
	/**
     * 查询列表
     * 
     * @param bdapFormSec 信息
     * @return 集合
     */
	public List<BdapFormSec> selectBdapFormSecList(BdapFormSec bdapFormSec);
	
	/**
     * 新增
     * 
     * @param bdapFormSec 信息
     * @return 结果
     */
	public int insertBdapFormSec(BdapFormSec bdapFormSec);
	
	/**
     * 修改
     * 
     * @param bdapFormSec 信息
     * @return 结果
     */
	public int updateBdapFormSec(BdapFormSec bdapFormSec);
		
	/**
     * 删除信息
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteBdapFormSecByIds(String ids);
	
	/**
     * 查询列表
     * 
     * @param bdapFormId
     * @return BdapFormSecName集合
     */
	public List<BdapFormSecNameVo> listBdapFormSecName(Long formId);
	
	/**
     * 查询列表
     * 
     * @param bdapFormId
     * @return BdapFormSec集合
     */
	public List<BdapFormSec> listBdapFormSecByFormId(Long formId);
	
}