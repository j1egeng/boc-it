package com.bocit.opwt.service;

import com.bocit.opwt.domain.OpwtApp;
import org.apache.ibatis.annotations.Param;

import java.text.ParseException;
import java.util.Date;
import java.util.List;

/**
 *  服务层
 * 
 * @author Yumin
 * @date 2021-07-15
 */
public interface IOpwtAppService 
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



	public List<OpwtApp> selectOpwtAppListByDate(Date startDate, Date endDate);

	/**
     * 新增
     * 
     * @param opwtApp 信息
     * @return 结果
     */
	public int insertOpwtApp(OpwtApp opwtApp) throws ParseException;
	
	/**
     * 修改
     * 
     * @param opwtApp 信息
     * @return 结果
     */
	public int updateOpwtApp(OpwtApp opwtApp);
		
	/**
     * 删除信息
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	public int deleteOpwtAppByIds(String ids);


	public String getRefNoForOpwt();
	
}