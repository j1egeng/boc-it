package com.bocit.bdap.mapper;

import java.util.List;

import com.bocit.bdap.domain.BdapBusiness;

/**
 * 数据层
 *
 * @author Yumin
 * @date 2021-04-23
 */
public interface BdapBusinessMapper {
    /**
     * 查询信息
     *
     * @param id ID
     * @return 信息
     */
    public BdapBusiness selectBdapBusinessById(Integer id);

    /**
     * 查询列表
     *
     * @param bdapBusiness 信息
     * @return 集合
     */
    public List<BdapBusiness> selectBdapBusinessList(BdapBusiness bdapBusiness);

    /**
     * 新增
     *
     * @param bdapBusiness 信息
     * @return 结果
     */
    public int insertBdapBusiness(BdapBusiness bdapBusiness);

    /**
     * 修改
     *
     * @param bdapBusiness 信息
     * @return 结果
     */
    public int updateBdapBusiness(BdapBusiness bdapBusiness);

    /**
     * 删除
     *
     * @param id ID
     * @return 结果
     */
    public int deleteBdapBusinessById(Integer id);

    /**
     * 批量删除
     *
     * @param ids 需要删除的数据ID
     * @return 结果
     */
    public int deleteBdapBusinessByIds(String[] ids);

}