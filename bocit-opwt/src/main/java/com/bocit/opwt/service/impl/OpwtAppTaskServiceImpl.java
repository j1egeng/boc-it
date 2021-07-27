package com.bocit.opwt.service.impl;

import java.util.List;

import com.bocit.opwt.domain.OpwtTaskDetail;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.bocit.opwt.mapper.OpwtAppTaskMapper;
import com.bocit.opwt.domain.OpwtAppTask;
import com.bocit.opwt.entity.vo.OpwtAppTaskVo;
import com.bocit.opwt.service.IOpwtAppTaskService;
import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-07-15
 */
@Service
public class OpwtAppTaskServiceImpl implements IOpwtAppTaskService 
{
	@Autowired
	private OpwtAppTaskMapper opwtAppTaskMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public OpwtAppTask selectOpwtAppTaskById(Integer id)
	{
	    return opwtAppTaskMapper.selectOpwtAppTaskById(id);
	}
	
	/**
     * 查询列表
     * 
     * @param opwtAppTask 信息
     * @return 集合
     */
	@Override
	public List<OpwtAppTask> selectOpwtAppTaskList(OpwtAppTask opwtAppTask)
	{
	    return opwtAppTaskMapper.selectOpwtAppTaskList(opwtAppTask);
	}


	@Override
	public List<OpwtAppTask> selectOpwtTaskDetailListByAppId(Integer id) {
		return opwtAppTaskMapper.selectOpwtTaskDetailListByAppId(id);
	}
    /**
     * 新增
     * 
     * @param opwtAppTask 信息
     * @return 结果
     */
	@Override
	public int insertOpwtAppTask(OpwtAppTask opwtAppTask)
	{
	    return opwtAppTaskMapper.insertOpwtAppTask(opwtAppTask);
	}
	
	/**
     * 修改
     * 
     * @param opwtAppTask 信息
     * @return 结果
     */
	@Override
	public int updateOpwtAppTask(OpwtAppTask opwtAppTask)
	{
	    return opwtAppTaskMapper.updateOpwtAppTask(opwtAppTask);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteOpwtAppTaskByIds(String ids)
	{
		return opwtAppTaskMapper.deleteOpwtAppTaskByIds(Convert.toStrArray(ids));
	}
	
	/**
     * 查询信息
     * 
     * @param appId ID
     * @return 信息
     */
	@Override
	public List<OpwtAppTaskVo> listOpwtAppTaskVoByAppId(Integer appId) {
		return opwtAppTaskMapper.listOpwtAppTaskVoByAppId(appId);
	}


	
}