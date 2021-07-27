package com.bocit.serverroom.service.impl;

import java.util.List;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bocit.serverroom.mapper.OperLogMapper;
import com.bocit.serverroom.mapper.VisitorMapper;
import com.bocit.serverroom.domain.OperLog;
import com.bocit.serverroom.domain.Visitor;
import com.bocit.serverroom.service.IVisitorService;
import com.bocit.common.core.text.Convert;
import com.bocit.common.enums.VisitorType;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2019-05-14
 */
@Service
public class VisitorServiceImpl implements IVisitorService 
{
	@Autowired
	private VisitorMapper visitorMapper;
	
	@Autowired
	private OperLogMapper operLogMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public Visitor selectVisitorById(Integer id)
	{
	    return visitorMapper.selectVisitorById(id);
	}
	
	/**
     * 查询列表
     * 
     * @param visitor 信息
     * @return 集合
     */
	@Override
	public List<Visitor> selectVisitorList(Visitor visitor)
	{
	    return visitorMapper.selectVisitorList(visitor);
	}
	
    /**
     * 新增
     * 
     * @param visitor 信息
     * @return 结果
     */
	@Override
	public int insertVisitor(Visitor visitor)
	{
	    return visitorMapper.insertVisitor(visitor);
	}
	
	/**
     * 修改
     * 
     * @param visitor 信息
     * @return 结果
     */
	@Override
	@Transactional(rollbackFor = Exception.class)
	public int updateVisitor(Visitor visitor)
	{
	    int rows = visitorMapper.updateVisitor(visitor);
	    
	    OperLog operLog = new OperLog(visitor);
	    operLogMapper.insertOperLog(operLog);
	    return rows;
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteVisitorByIds(String ids)
	{
		return visitorMapper.deleteVisitorByIds(Convert.toStrArray(ids));
	}
	
}