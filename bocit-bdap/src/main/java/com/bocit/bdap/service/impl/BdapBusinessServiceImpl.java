package com.bocit.bdap.service.impl;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.bocit.bdap.domain.BdapBusiness;
import com.bocit.bdap.mapper.BdapBusinessMapper;
import com.bocit.bdap.service.IBdapBusinessService;
import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Service
public class BdapBusinessServiceImpl implements IBdapBusinessService 
{
	@Autowired
	private BdapBusinessMapper bdapBusinessMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public BdapBusiness selectBdapBusinessById(Integer id)
	{
	    return bdapBusinessMapper.selectBdapBusinessById(id);
	}
	
	/**
     * 查询列表
     * 
     * @param bdapBusiness 信息
     * @return 集合
     */
	@Override
	public List<BdapBusiness> selectBdapBusinessList(BdapBusiness bdapBusiness)
	{
	    return bdapBusinessMapper.selectBdapBusinessList(bdapBusiness);
	}
	
    /**
     * 新增
     * 
     * @param bdapBusiness 信息
     * @return 结果
     */
	@Override
	public int insertBdapBusiness(BdapBusiness bdapBusiness)
	{
	    return bdapBusinessMapper.insertBdapBusiness(bdapBusiness);
	}
	
	/**
     * 修改
     * 
     * @param bdapBusiness 信息
     * @return 结果
     */
	@Override
	public int updateBdapBusiness(BdapBusiness bdapBusiness)
	{
	    return bdapBusinessMapper.updateBdapBusiness(bdapBusiness);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteBdapBusinessByIds(String ids)
	{
		return bdapBusinessMapper.deleteBdapBusinessByIds(Convert.toStrArray(ids));
	}

	@Override
	public int deleteBdapBusinessById(Integer id) {
		return bdapBusinessMapper.deleteBdapBusinessById(id);
	}

}