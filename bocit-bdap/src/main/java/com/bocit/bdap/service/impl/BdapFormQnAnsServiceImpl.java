package com.bocit.bdap.service.impl;

import java.util.List;

import org.apache.ibatis.annotations.Param;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.bocit.bdap.domain.BdapFormQnAns;
import com.bocit.bdap.entity.vo.BdapFormQnAnsVo;
import com.bocit.bdap.mapper.BdapFormQnAnsMapper;
import com.bocit.bdap.service.IBdapFormQnAnsService;
import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Service
public class BdapFormQnAnsServiceImpl implements IBdapFormQnAnsService 
{
	@Autowired
	private BdapFormQnAnsMapper bdapFormQnAnsMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public BdapFormQnAns selectBdapFormQnAnsById(Long id)
	{
	    return bdapFormQnAnsMapper.selectBdapFormQnAnsById(id);
	}

	@Override
	public List<BdapFormQnAns> selectBdapFormQnAnsByQnId(Long id) {
		return bdapFormQnAnsMapper.selectBdapFormQnAnsByQnId(id);
	}

	/**
     * 查询列表
     * 
     * @param bdapFormQnAns 信息
     * @return 集合
     */
	@Override
	public List<BdapFormQnAns> selectBdapFormQnAnsList(BdapFormQnAns bdapFormQnAns)
	{
	    return bdapFormQnAnsMapper.selectBdapFormQnAnsList(bdapFormQnAns);
	}
	
    /**
     * 新增
     * 
     * @param bdapFormQnAns 信息
     * @return 结果
     */
	@Override
	public int insertBdapFormQnAns(BdapFormQnAns bdapFormQnAns)
	{
	    return bdapFormQnAnsMapper.insertBdapFormQnAns(bdapFormQnAns);
	}
	
	/**
     * 修改
     * 
     * @param bdapFormQnAns 信息
     * @return 结果
     */
	@Override
	public int updateBdapFormQnAns(BdapFormQnAns bdapFormQnAns)
	{
	    return bdapFormQnAnsMapper.updateBdapFormQnAns(bdapFormQnAns);
	}



	@Override
	public List<BdapFormQnAnsVo> listFormQnAnsByAppId(Integer appId) {
		return bdapFormQnAnsMapper.listFormQnAnsByAppId(appId);
	}

	@Override
	public BdapFormQnAns selectBdapFormQnAnsByQnIdAppId(@Param("qnId")Long qnId, @Param("appId")Integer appId) {
		return bdapFormQnAnsMapper.selectBdapFormQnAnsByQnIdAppId(qnId, appId);
	}

}