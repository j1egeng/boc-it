package com.bocit.bdap.service;

import java.util.List;

import com.bocit.bdap.domain.BdapComment;
import com.bocit.bdap.entity.vo.BdapCommentVo;

/**
 *  服务层
 * 
 * @author Yumin
 * @date 2021-04-23
 */
public interface IBdapCommentService 
{
	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
	public BdapComment selectBdapCommentById(Integer id);
	
	/**
     * 查询列表
     * 
     * @param bdapComment 信息
     * @return 集合
     */
	public List<BdapComment> selectBdapCommentList(BdapComment bdapComment);
	
	/**
     * 新增
     * 
     * @param bdapComment 信息
     * @return 结果
     */
	public int insertBdapComment(BdapComment bdapComment);
	
	/**
     * 修改
     * 
     * @param bdapComment 信息
     * @return 结果
     */
	public int updateBdapComment(BdapComment bdapComment);
		
	/**
     * 删除信息
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteBdapCommentByIds(String ids);

	/**
	 * 查询信息
	 *
	 * @param appId
	 * @return comment信息集合
	 */
	public List<BdapCommentVo> listCommentsByAppId(Integer appId);
	
	/**
	 * 查询信息
	 *
	 * @param assignee, assignGroup
	 * @return comment信息集合
	 */
	public List<BdapComment> listCommentsByAssigneeAndGroup(String assignee, String assignGroup);
	
	/**
	 * 查询最新一条comment
	 *
	 * @param appId, actionType
	 * @return comment信息
	 */
	public BdapComment getLastCommentByAppIdActionType(Integer appId, String actionType);

}