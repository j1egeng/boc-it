package com.bocit.opwt.service.impl;

import java.util.Date;
import java.util.List;

import com.bocit.opwt.domain.OpwtApp;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.bocit.opwt.mapper.OpwtTaskDetailMapper;
import com.bocit.opwt.domain.OpwtTaskDetail;
import com.bocit.opwt.service.IOpwtTaskDetailService;
import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-07-15
 */
@Service
public class OpwtTaskDetailServiceImpl implements IOpwtTaskDetailService 
{
	@Autowired
	private OpwtTaskDetailMapper opwtTaskDetailMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public OpwtTaskDetail selectOpwtTaskDetailById(Integer id)
	{
	    return opwtTaskDetailMapper.selectOpwtTaskDetailById(id);
	}

	/**
	 * 查询列表
	 *
	 * @param id ID
	 * @return 集合
	 */
	public List<OpwtTaskDetail> selectOpwtTaskDetailByTaskId(Integer id)
	{
		return opwtTaskDetailMapper.selectOpwtTaskDetailByTaskId(id);
	}


	/**
     * 查询列表
     * 
     * @param opwtTaskDetail 信息
     * @return 集合
     */
	@Override
	public List<OpwtTaskDetail> selectOpwtTaskDetailList(OpwtTaskDetail opwtTaskDetail)
	{
	    return opwtTaskDetailMapper.selectOpwtTaskDetailList(opwtTaskDetail);
	}
	
    /**
     * 新增
     * 
     * @param opwtTaskDetail 信息
     * @return 结果
     */
	@Override
	public int insertOpwtTaskDetail(OpwtTaskDetail opwtTaskDetail)
	{
	    return opwtTaskDetailMapper.insertOpwtTaskDetail(opwtTaskDetail);
	}
	
	/**
     * 修改
     * 
     * @param opwtTaskDetail 信息
     * @return 结果
     */
	@Override
	public int updateOpwtTaskDetail(OpwtTaskDetail opwtTaskDetail)
	{
	    return opwtTaskDetailMapper.updateOpwtTaskDetail(opwtTaskDetail);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteOpwtTaskDetailByIds(String ids)
	{
		return opwtTaskDetailMapper.deleteOpwtTaskDetailByIds(Convert.toStrArray(ids));
	}
	
}