package com.bocit.bdap.mapper;

import java.util.List;
import java.util.Map;

import com.bocit.bdap.domain.BdapFormSec;
import com.bocit.bdap.entity.vo.BdapFormSecNameVo;	

/**
 *  数据层
 * 
 * @author Yumin
 * @date 2021-04-23
 */
public interface BdapFormSecMapper 
{
	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
	public BdapFormSec selectBdapFormSecById(Long id);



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
     * 删除
     * 
     * @param id ID
     * @return 结果
     */
	public int deleteBdapFormSecById(Long id);
	
	/**
     * 批量删除
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteBdapFormSecByIds(String[] ids);

	/**
     * 根据formId列出form section names
     * 
     * @param formId
     * @return 结果
     */
	public List<BdapFormSecNameVo> listBdapFormSecName(Long formId);

	public List<BdapFormSec> listBdapFormSecByFormId(Long formId);
	
}