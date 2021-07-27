package com.bocit.bdap.service.impl;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.bocit.bdap.domain.SysAuditTrail;
import com.bocit.bdap.mapper.SysAuditTrailMapper;
import com.bocit.bdap.service.ISysAuditTrailService;
import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Service
public class SysAuditTrailServiceImpl implements ISysAuditTrailService 
{
	@Autowired
	private SysAuditTrailMapper sysAuditTrailMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public SysAuditTrail selectSysAuditTrailById(Integer id)
	{
	    return sysAuditTrailMapper.selectSysAuditTrailById(id);
	}
	
	/**
     * 查询列表
     * 
     * @param sysAuditTrail 信息
     * @return 集合
     */
	@Override
	public List<SysAuditTrail> selectSysAuditTrailList(SysAuditTrail sysAuditTrail)
	{
	    return sysAuditTrailMapper.selectSysAuditTrailList(sysAuditTrail);
	}
	
    /**
     * 新增
     * 
     * @param sysAuditTrail 信息
     * @return 结果
     */
	@Override
	public int insertSysAuditTrail(SysAuditTrail sysAuditTrail)
	{
	    return sysAuditTrailMapper.insertSysAuditTrail(sysAuditTrail);
	}
	
	/**
     * 修改
     * 
     * @param sysAuditTrail 信息
     * @return 结果
     */
	@Override
	public int updateSysAuditTrail(SysAuditTrail sysAuditTrail)
	{
	    return sysAuditTrailMapper.updateSysAuditTrail(sysAuditTrail);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteSysAuditTrailByIds(String ids)
	{
		return sysAuditTrailMapper.deleteSysAuditTrailByIds(Convert.toStrArray(ids));
	}
	
}