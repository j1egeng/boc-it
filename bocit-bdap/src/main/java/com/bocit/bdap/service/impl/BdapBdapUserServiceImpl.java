package com.bocit.bdap.service.impl;

import java.util.List;

import com.bocit.bdap.domain.BdapSysUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.bocit.bdap.mapper.BdapUserMapper;
import com.bocit.bdap.service.BdapUserService;
import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-04-26
 */
@Service
public class BdapBdapUserServiceImpl implements BdapUserService
{
	@Autowired
	private BdapUserMapper bdapUserMapper;

	/**
     * 查询信息
     * 
     * @param userId ID
     * @return 信息
     */
    @Override
	public BdapSysUser selectSysUserById(Long userId)
	{
	    return bdapUserMapper.selectSysUserById(userId);
	}
	
	/**
     * 查询列表
     * 
     * @param bdapSysUser 信息
     * @return 集合
     */
	@Override
	public List<BdapSysUser> selectSysUserList(BdapSysUser bdapSysUser)
	{
	    return bdapUserMapper.selectSysUserList(bdapSysUser);
	}
	
    /**
     * 新增
     * 
     * @param bdapSysUser 信息
     * @return 结果
     */
	@Override
	public int insertSysUser(BdapSysUser bdapSysUser)
	{
	    return bdapUserMapper.insertSysUser(bdapSysUser);
	}
	
	/**
     * 修改
     * 
     * @param bdapSysUser 信息
     * @return 结果
     */
	@Override
	public int updateSysUser(BdapSysUser bdapSysUser)
	{
	    return bdapUserMapper.updateSysUser(bdapSysUser);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteSysUserByIds(String ids)
	{
		return bdapUserMapper.deleteSysUserByIds(Convert.toStrArray(ids));
	}
	
}