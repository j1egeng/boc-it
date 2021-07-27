package com.bocit.bdap.service.impl;

import java.util.List;

import com.bocit.bdap.domain.BdapSysDept;
import com.bocit.bdap.mapper.BdapSysDeptMapper;
import com.bocit.bdap.service.IBdapSysDeptService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-05-12
 */
@Service
public class BdapSysDeptServiceImpl implements IBdapSysDeptService
{
	@Autowired
	private BdapSysDeptMapper sysDeptMapper;

	/**
     * 查询信息
     * 
     * @param deptId ID
     * @return 信息
     */
    @Override
	public BdapSysDept selectSysDeptById(Long deptId)
	{
	    return sysDeptMapper.selectSysDeptById(deptId);
	}
	
	/**
     * 查询列表
     * 
     * @param bdapSysDept 信息
     * @return 集合
     */
	@Override
	public List<BdapSysDept> selectSysDeptList(BdapSysDept bdapSysDept)
	{
	    return sysDeptMapper.selectSysDeptList(bdapSysDept);
	}
	
    /**
     * 新增
     * 
     * @param bdapSysDept 信息
     * @return 结果
     */
	@Override
	public int insertSysDept(BdapSysDept bdapSysDept)
	{
	    return sysDeptMapper.insertSysDept(bdapSysDept);
	}
	
	/**
     * 修改
     * 
     * @param bdapSysDept 信息
     * @return 结果
     */
	@Override
	public int updateSysDept(BdapSysDept bdapSysDept)
	{
	    return sysDeptMapper.updateSysDept(bdapSysDept);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteSysDeptByIds(String ids)
	{
		return sysDeptMapper.deleteSysDeptByIds(Convert.toStrArray(ids));
	}
	
}