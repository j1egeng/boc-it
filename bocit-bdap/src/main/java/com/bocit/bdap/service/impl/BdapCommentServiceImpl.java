package com.bocit.bdap.service.impl;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.bocit.bdap.domain.BdapComment;
import com.bocit.bdap.entity.vo.BdapCommentVo;
import com.bocit.bdap.mapper.BdapCommentMapper;
import com.bocit.bdap.service.IBdapCommentService;
import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Service
public class BdapCommentServiceImpl implements IBdapCommentService 
{
	@Autowired
	private BdapCommentMapper bdapCommentMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public BdapComment selectBdapCommentById(Integer id)
	{
	    return bdapCommentMapper.selectBdapCommentById(id);
	}
	
	/**
     * 查询列表
     * 
     * @param bdapComment 信息
     * @return 集合
     */
	@Override
	public List<BdapComment> selectBdapCommentList(BdapComment bdapComment)
	{
	    return bdapCommentMapper.selectBdapCommentList(bdapComment);
	}
	
    /**
     * 新增
     * 
     * @param bdapComment 信息
     * @return 结果
     */
	@Override
	public int insertBdapComment(BdapComment bdapComment)
	{
	    return bdapCommentMapper.insertBdapComment(bdapComment);
	}
	
	/**
     * 修改
     * 
     * @param bdapComment 信息
     * @return 结果
     */
	@Override
	public int updateBdapComment(BdapComment bdapComment)
	{
	    return bdapCommentMapper.updateBdapComment(bdapComment);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteBdapCommentByIds(String ids)
	{
		return bdapCommentMapper.deleteBdapCommentByIds(Convert.toStrArray(ids));
	}

	/**
	 * 查询信息
	 *
	 * @param appId
	 * @return comment信息集合
	 */
	@Override
	public List<BdapCommentVo> listCommentsByAppId(Integer appId) {
		return bdapCommentMapper.listCommentsByAppId(appId);
	}
	
	/**
	 * 查询信息
	 *
	 * @param assignee, assignGroup
	 * @return comment信息集合
	 */
	@Override
	public List<BdapComment> listCommentsByAssigneeAndGroup(String assignee, String assignGroup) {
		return bdapCommentMapper.listCommentsByAssigneeAndGroup(assignee,assignGroup);
	}
	
	/**
	 * 查询最新一条comment
	 *
	 * @param appId, actionType
	 * @return comment信息
	 */
	@Override
	public BdapComment getLastCommentByAppIdActionType(Integer appId, String actionType) {
		return bdapCommentMapper.getLastCommentByAppIdActionType(appId,actionType);
	}

}