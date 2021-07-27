package com.bocit.opwt.service.impl;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.bocit.opwt.mapper.OpwtTaskTypeMapper;
import com.bocit.opwt.domain.OpwtTaskType;
import com.bocit.opwt.service.IOpwtTaskTypeService;
import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-07-15
 */
@Service
public class OpwtTaskTypeServiceImpl implements IOpwtTaskTypeService 
{
	@Autowired
	private OpwtTaskTypeMapper opwtTaskTypeMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public OpwtTaskType selectOpwtTaskTypeById(Integer id)
	{
	    return opwtTaskTypeMapper.selectOpwtTaskTypeById(id);
	}
	
	/**
     * 查询列表
     * 
     * @param opwtTaskType 信息
     * @return 集合
     */
	@Override
	public List<OpwtTaskType> selectOpwtTaskTypeList(OpwtTaskType opwtTaskType)
	{
	    return opwtTaskTypeMapper.selectOpwtTaskTypeList(opwtTaskType);
	}
	
    /**
     * 新增
     * 
     * @param opwtTaskType 信息
     * @return 结果
     */
	@Override
	public int insertOpwtTaskType(OpwtTaskType opwtTaskType)
	{
	    return opwtTaskTypeMapper.insertOpwtTaskType(opwtTaskType);
	}
	
	/**
     * 修改
     * 
     * @param opwtTaskType 信息
     * @return 结果
     */
	@Override
	public int updateOpwtTaskType(OpwtTaskType opwtTaskType)
	{
	    return opwtTaskTypeMapper.updateOpwtTaskType(opwtTaskType);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteOpwtTaskTypeByIds(String ids)
	{
		return opwtTaskTypeMapper.deleteOpwtTaskTypeByIds(Convert.toStrArray(ids));
	}
	
}