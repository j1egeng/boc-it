package com.bocit.bdap.mapper;

import java.util.List;

import com.bocit.bdap.domain.BdapAttachment;

/**
 * 数据层
 *
 * @author Yumin
 * @date 2021-04-23
 */
public interface BdapAttachmentMapper {
    /**
     * 查询信息
     *
     * @param id ID
     * @return 信息
     */
    public BdapAttachment selectBdapAttachmentById(Long id);

    /**
     * 查询列表
     *
     * @param bdapAttachment 信息
     * @return 集合
     */
    public List<BdapAttachment> selectBdapAttachmentList(BdapAttachment bdapAttachment);

    /**
     * 新增
     *
     * @param bdapAttachment 信息
     * @return 结果
     */
    public int insertBdapAttachment(BdapAttachment bdapAttachment);

    /**
     * 修改
     *
     * @param bdapAttachment 信息
     * @return 结果
     */
    public int updateBdapAttachment(BdapAttachment bdapAttachment);

    /**
     * 删除
     *
     * @param id ID
     * @return 结果
     */
    public int deleteBdapAttachmentById(Long id);

    /**
     * 批量删除
     *
     * @param ids 需要删除的数据ID
     * @return 结果
     */
    public int deleteBdapAttachmentByIds(String[] ids);

}