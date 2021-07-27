package com.bocit.serverroom.service.impl;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.bocit.serverroom.mapper.OperLogMapper;
import com.bocit.serverroom.domain.OperLog;
import com.bocit.serverroom.service.IOperLogService;
import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2019-05-14
 */
@Service
public class OperLogServiceImpl implements IOperLogService 
{
	@Autowired
	private OperLogMapper operLogMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public OperLog selectOperLogById(Integer id)
	{
	    return operLogMapper.selectOperLogById(id);
	}
	
	/**
     * 查询列表
     * 
     * @param operLog 信息
     * @return 集合
     */
	@Override
	public List<OperLog> selectOperLogList(OperLog operLog)
	{
	    return operLogMapper.selectOperLogList(operLog);
	}
	
    /**
     * 新增
     * 
     * @param operLog 信息
     * @return 结果
     */
	@Override
	public int insertOperLog(OperLog operLog)
	{
	    return operLogMapper.insertOperLog(operLog);
	}
	
	/**
     * 修改
     * 
     * @param operLog 信息
     * @return 结果
     */
	@Override
	public int updateOperLog(OperLog operLog)
	{
	    return operLogMapper.updateOperLog(operLog);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteOperLogByIds(String ids)
	{
		return operLogMapper.deleteOperLogByIds(Convert.toStrArray(ids));
	}
	
}