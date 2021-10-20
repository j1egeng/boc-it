package com.bocit.bdap.service.impl;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.bocit.bdap.domain.BdapFormSec;
import com.bocit.bdap.entity.vo.BdapFormSecNameVo;
import com.bocit.bdap.mapper.BdapFormSecMapper;
import com.bocit.bdap.service.IBdapFormSecService;
import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Service
public class BdapFormSecServiceImpl implements IBdapFormSecService 
{
	@Autowired
	private BdapFormSecMapper bdapFormSecMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public BdapFormSec selectBdapFormSecById(Long id)
	{
	    return bdapFormSecMapper.selectBdapFormSecById(id);
	}

	@Override
	public List<BdapFormSec> selectBdapFormSecByFormId(Long id) {
		return bdapFormSecMapper.selectBdapFormSecByFormId(id);
	}

	/**
     * 查询列表
     * 
     * @param bdapFormSec 信息
     * @return 集合
     */
	@Override
	public List<BdapFormSec> selectBdapFormSecList(BdapFormSec bdapFormSec)
	{
	    return bdapFormSecMapper.selectBdapFormSecList(bdapFormSec);
	}
	
    /**
     * 新增
     * 
     * @param bdapFormSec 信息
     * @return 结果
     */
	@Override
	public int insertBdapFormSec(BdapFormSec bdapFormSec)
	{
	    return bdapFormSecMapper.insertBdapFormSec(bdapFormSec);
	}
	
	/**
     * 修改
     * 
     * @param bdapFormSec 信息
     * @return 结果
     */
	@Override
	public int updateBdapFormSec(BdapFormSec bdapFormSec)
	{
	    return bdapFormSecMapper.updateBdapFormSec(bdapFormSec);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteBdapFormSecByIds(String ids)
	{
		return bdapFormSecMapper.deleteBdapFormSecByIds(Convert.toStrArray(ids));
	}

	@Override
	public List<BdapFormSecNameVo> listBdapFormSecName(Long formId) {
		return bdapFormSecMapper.listBdapFormSecName(formId);
	}

	@Override
	public List<BdapFormSec> listBdapFormSecByFormId(Long formId) {
		return bdapFormSecMapper.listBdapFormSecByFormId(formId);
	}
	
}