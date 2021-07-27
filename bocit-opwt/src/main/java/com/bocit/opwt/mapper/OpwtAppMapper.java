package com.bocit.opwt.mapper;

import com.bocit.opwt.domain.OpwtApp;
import com.bocit.opwt.domain.OpwtAppTask;
import org.apache.ibatis.annotations.Param;

import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 *  数据层
 * 
 * @author Yumin
 * @date 2021-07-15
 */
public interface OpwtAppMapper 
{
	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
	public OpwtApp selectOpwtAppById(Integer id);
	
	/**
     * 查询列表
     * 
     * @param opwtApp 信息
     * @return 集合
     */
	public List<OpwtApp> selectOpwtAppList(OpwtApp opwtApp);


	public List<OpwtApp> selectOpwtAppListByDate(@Param("startDate") Date startDate, @Param("endDate") Date endDate);

	public List<OpwtApp> selectOpwtTaskDetailListByAppId(Integer id);


	/**
     * 新增
     * 
     * @param opwtApp 信息
     * @return 结果
     */
	public int insertOpwtApp(OpwtApp opwtApp);
	
	/**
     * 修改
     * 
     * @param opwtApp 信息
     * @return 结果
     */
	public int updateOpwtApp(OpwtApp opwtApp);
	
	/**
     * 删除
     * 
     * @param id ID
     * @return 结果
     */
	public int deleteOpwtAppById(Integer id);
	
	/**
     * 批量删除
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteOpwtAppByIds(String[] ids);

	public OpwtApp selectOpwtAppByDate(@Param("date") Date date, @Param("type") Integer type);


	public String generateRefNoForOpwt(Map<String, String> ref);
	
}