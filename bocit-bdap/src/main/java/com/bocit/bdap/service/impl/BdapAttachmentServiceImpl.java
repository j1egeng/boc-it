package com.bocit.bdap.service.impl;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.bocit.bdap.domain.BdapAttachment;
import com.bocit.bdap.mapper.BdapAttachmentMapper;
import com.bocit.bdap.service.IBdapAttachmentService;
import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Service
public class BdapAttachmentServiceImpl implements IBdapAttachmentService 
{
	@Autowired
	private BdapAttachmentMapper bdapAttachmentMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public BdapAttachment selectBdapAttachmentById(Long id)
	{
	    return bdapAttachmentMapper.selectBdapAttachmentById(id);
	}
	
	/**
     * 查询列表
     * 
     * @param bdapAttachment 信息
     * @return 集合
     */
	@Override
	public List<BdapAttachment> selectBdapAttachmentList(BdapAttachment bdapAttachment)
	{
	    return bdapAttachmentMapper.selectBdapAttachmentList(bdapAttachment);
	}
	
    /**
     * 新增
     * 
     * @param bdapAttachment 信息
     * @return 结果
     */
	@Override
	public int insertBdapAttachment(BdapAttachment bdapAttachment)
	{
	    return bdapAttachmentMapper.insertBdapAttachment(bdapAttachment);
	}
	
	/**
     * 修改
     * 
     * @param bdapAttachment 信息
     * @return 结果
     */
	@Override
	public int updateBdapAttachment(BdapAttachment bdapAttachment)
	{
	    return bdapAttachmentMapper.updateBdapAttachment(bdapAttachment);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteBdapAttachmentByIds(String ids)
	{
		return bdapAttachmentMapper.deleteBdapAttachmentByIds(Convert.toStrArray(ids));
	}
	
}