package com.bocit.bdap.mapper;

import java.util.List;

import com.bocit.bdap.domain.BdapComment;
import org.apache.ibatis.annotations.Param;
import com.bocit.bdap.domain.BdapComment;
import com.bocit.bdap.entity.vo.BdapCommentVo;

/**
 *  数据层
 * 
 * @author Yumin
 * @date 2021-04-23
 */
public interface BdapCommentMapper 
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
     * 删除
     * 
     * @param id ID
     * @return 结果
     */
	public int deleteBdapCommentById(Integer id);
	
	/**
     * 批量删除
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteBdapCommentByIds(String[] ids);

	/**
	 * 查询信息
	 *
	 * @param appId appId
	 * @return 信息
	 */
	public List<BdapCommentVo> listCommentsByAppId(Integer appId);

	public List<BdapComment> listCommentsByAssigneeAndGroup(@Param("assignee") String assignee, @Param("assignGroup") String assignGroup);

	public BdapComment getLastCommentByAppIdActionType(@Param("appId") Integer appId, @Param("actionType") String actionType);

}