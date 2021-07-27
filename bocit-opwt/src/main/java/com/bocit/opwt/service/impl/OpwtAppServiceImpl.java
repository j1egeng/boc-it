package com.bocit.opwt.service.impl;

import java.text.ParseException;
import java.time.LocalDate;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.bocit.opwt.domain.OpwtTaskDetail;
import com.bocit.opwt.util.DateConvention;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import com.bocit.opwt.mapper.OpwtAppMapper;
import com.bocit.opwt.domain.OpwtApp;
import com.bocit.opwt.service.IOpwtAppService;
import com.bocit.common.core.text.Convert;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-07-15
 */
@Service
public class OpwtAppServiceImpl implements IOpwtAppService 
{
	@Autowired
	private OpwtAppMapper opwtAppMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public OpwtApp selectOpwtAppById(Integer id)
	{
	    return opwtAppMapper.selectOpwtAppById(id);
	}
	
	/**
     * 查询列表
     * 
     * @param opwtApp 信息
     * @return 集合
     */
	@Override
	public List<OpwtApp> selectOpwtAppList(OpwtApp opwtApp)
	{
	    return opwtAppMapper.selectOpwtAppList(opwtApp);
	}

	@Override
	public List<OpwtApp> selectOpwtAppListByDate(Date startDate, Date endDate) {
		return opwtAppMapper.selectOpwtAppListByDate(startDate,endDate);
	}



	/**
     * 新增
     * 
     * @param opwtApp 信息
     * @return 结果
     */
	@Override
	public int insertOpwtApp(OpwtApp opwtApp) throws ParseException {
		OpwtApp opwt = opwtAppMapper.selectOpwtAppByDate(opwtApp.getTaskDate(), opwtApp.getTaskTypeId());
		if (opwt==null){
			opwtAppMapper.insertOpwtApp(opwtApp);
			return opwtApp.getId();
		}else{
			return 0;
		}
	}
	
	/**
     * 修改
     * 
     * @param opwtApp 信息
     * @return 结果
     */
	@Override
	public int updateOpwtApp(OpwtApp opwtApp)
	{
	    return opwtAppMapper.updateOpwtApp(opwtApp);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteOpwtAppByIds(String ids)
	{

		return opwtAppMapper.deleteOpwtAppByIds(Convert.toStrArray(ids));
	}

	@Override
	public synchronized String getRefNoForOpwt() {
		Map<String, String> ref = new HashMap<>();
		ref.put("refNo", null);
		opwtAppMapper.generateRefNoForOpwt(ref);
		return ref.get("refNo");
	}
	
}