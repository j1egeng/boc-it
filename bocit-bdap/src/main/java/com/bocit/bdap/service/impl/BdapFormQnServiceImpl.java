package com.bocit.bdap.service.impl;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.bocit.bdap.domain.BdapFormQn;
import com.bocit.bdap.mapper.BdapFormQnMapper;
import com.bocit.bdap.service.IBdapFormQnService;
import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Service
public class BdapFormQnServiceImpl implements IBdapFormQnService 
{
	@Autowired
	private BdapFormQnMapper bdapFormQnMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public BdapFormQn selectBdapFormQnById(Long id)
	{
	    return bdapFormQnMapper.selectBdapFormQnById(id);
	}

	@Override
	public List<BdapFormQn> selectBdapFormQnBySecId(Long id) {
		return bdapFormQnMapper.selectBdapFormQnBySecId(id);
	}

	/**
     * 查询列表
     * 
     * @param bdapFormQn 信息
     * @return 集合
     */
	@Override
	public List<BdapFormQn> selectBdapFormQnList(BdapFormQn bdapFormQn)
	{
	    return bdapFormQnMapper.selectBdapFormQnList(bdapFormQn);
	}
	
    /**
     * 新增
     * 
     * @param bdapFormQn 信息
     * @return 结果
     */
	@Override
	public int insertBdapFormQn(BdapFormQn bdapFormQn)
	{
	    return bdapFormQnMapper.insertBdapFormQn(bdapFormQn);
	}
	
	/**
     * 修改
     * 
     * @param bdapFormQn 信息
     * @return 结果
     */
	@Override
	public int updateBdapFormQn(BdapFormQn bdapFormQn)
	{
	    return bdapFormQnMapper.updateBdapFormQn(bdapFormQn);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteBdapFormQnByIds(String ids)
	{
		return bdapFormQnMapper.deleteBdapFormQnByIds(Convert.toStrArray(ids));
	}
	
	/**
     * 查询formQn
     * 
     * @param formId 
     * @return 信息
     */
	@Override
	public List<BdapFormQn> listBdapFormQnByFormId(Long formId) {
		return bdapFormQnMapper.listBdapFormQnByFormId(formId);
	}
	
}