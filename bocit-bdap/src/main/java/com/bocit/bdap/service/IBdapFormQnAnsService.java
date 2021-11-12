package com.bocit.bdap.service;

import java.util.List;

import org.apache.ibatis.annotations.Param;

import com.bocit.bdap.domain.BdapFormQnAns;
import com.bocit.bdap.entity.vo.BdapFormQnAnsVo;

/**
 *  服务层
 * 
 * @author Yumin
 * @date 2021-04-23
 */
public interface IBdapFormQnAnsService 
{
	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
	public BdapFormQnAns selectBdapFormQnAnsById(Long id);

	public List<BdapFormQnAns> selectBdapFormQnAnsByQnId(Long id);
	/**
     * 查询列表
     * 
     * @param bdapFormQnAns 信息
     * @return 集合
     */
	public List<BdapFormQnAns> selectBdapFormQnAnsList(BdapFormQnAns bdapFormQnAns);
	
	/**
     * 新增
     * 
     * @param bdapFormQnAns 信息
     * @return 结果
     */
	public int insertBdapFormQnAns(BdapFormQnAns bdapFormQnAns);
	
	/**
     * 修改
     * 
     * @param bdapFormQnAns 信息
     * @return 结果
     */
	public int updateBdapFormQnAns(BdapFormQnAns bdapFormQnAns);
		

	/**
	 * 查询列表
	 *
	 * @param appId app id
	 * @return 集合
	 */
	public List<BdapFormQnAnsVo> listFormQnAnsByAppId(Integer appId);
	
	/**
	 * 查询单个qnAns
	 *
	 * @param qnId, appId
	 * @return qnAns
	 */
	public BdapFormQnAns selectBdapFormQnAnsByQnIdAppId(@Param("qnId")Long qnId, @Param("appId")Integer appId);
}