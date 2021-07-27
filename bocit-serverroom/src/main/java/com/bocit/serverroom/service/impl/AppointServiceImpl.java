package com.bocit.serverroom.service.impl;

import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.bocit.serverroom.mapper.AppointMapper;
import com.bocit.serverroom.mapper.VisitorMapper;
import com.bocit.serverroom.domain.Appoint;
import com.bocit.serverroom.domain.Visitor;
import com.bocit.serverroom.service.IAppointService;
import com.bocit.common.core.text.Convert;
import com.bocit.common.enums.AppointStatus;
import com.bocit.common.enums.PriorityStatus;
import com.bocit.common.enums.VisitorStatus;
import com.bocit.common.enums.VisitorType;
import com.bocit.common.utils.StringUtils;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2019-05-14
 */
@Service
public class AppointServiceImpl implements IAppointService 
{
	@Autowired
	private AppointMapper appointMapper;
	
	@Autowired
	private VisitorMapper visitorMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public Appoint selectAppointById(Integer id)
	{
	    return appointMapper.selectAppointById(id);
	}
	
	/**
     * 查询列表
     * 
     * @param appoint 信息
     * @return 集合
     */
	@Override
	public List<Appoint> selectAppointList(Appoint appoint)
	{
	    return appointMapper.selectAppointList(appoint);
	}
	
    /**
     * 新增
     * 
     * @param appoint 信息
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
	public int insertAppoint(Appoint appoint)
	{
		// Add new event
    	if (PriorityStatus.URGENT.getInfo().equals(appoint.getUrgent())) {
    		appoint.setAppStatus(AppointStatus.APPROVED.getInfo());
    	}
        int rows = appointMapper.insertAppoint(appoint);
        // Add new staff visitors
        insertAppointVisitor(appoint);
        return rows;
	}
	
	/**
     * 修改
     * 
     * @param appoint 信息
     * @return 结果
     */
	@Override
	public int updateAppoint(Appoint appoint)
	{
	    int rows = appointMapper.updateAppoint(appoint);
	    //update visitor status
	    
	    updateAppointVisitor(appoint);
	    return rows;
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteAppointByIds(String ids)
	{
		return appointMapper.deleteAppointByIds(Convert.toStrArray(ids));
	}
	
    /**
     * Approve/Reject appointment
     * 
     * @param ids 需要approve or reject的数据ID
     * @return 结果
     */
	@Override
	@Transactional(rollbackFor = Exception.class)
	public int processAppointByIds(String ids, String actionStatus, 
			String userName, Long actionOfficer) {
		//if actionStatus == 2, then Approve, otherwise Reject appointment by ids
		Integer[] appointments = Convert.toIntArray(ids);
		Appoint appoint = new Appoint();
		appoint.getParams().put("appointIds", appointments);
		appoint.setAppStatus(actionStatus);
		appoint.setUpdateBy(userName);
		appoint.setActionOfficer(actionOfficer);
		
		System.out.println("appointIds: " + ids);
		System.out.println("status: " + actionStatus);
		System.out.println("actionOfficer: " + actionOfficer);
		System.out.println("userName: " + userName);
		
		int rows = appointMapper.processAppointByIds(appoint);
		
		if (appointments != null && appointments.length > 0) {
			for (Integer appointId : appointments) {
				Visitor visitor = new Visitor();
				visitor.setAppointmentId(appointId);
				visitor.setPhase(AppointStatus.APPROVED.getInfo().equals(actionStatus) 
						? VisitorStatus.PENDING_VISIT.getInfo() : VisitorStatus.REJECTED.getInfo());
				visitor.setUpdateBy(userName);
				
				visitorMapper.updateVisitorByAppointId(visitor);
			}
		}
		return rows;
	}
	
	/**
     * 新增用户岗位信息
     * 
     * @param user 用户对象
     */
    public void insertAppointVisitor(Appoint appoint)
    {
        Long[] users = appoint.getUserIds();
        if (StringUtils.isNotNull(users))
        {
            // 新增Appointment与Visitor管理
            List<Visitor> list = new ArrayList<Visitor>();
            for (Long userId : users)
            {
            	Visitor visitor = new Visitor();
            	visitor.setAppointmentId(appoint.getId());
            	if (PriorityStatus.URGENT.getInfo().equals(appoint.getUrgent())) {
            		visitor.setPhase(VisitorStatus.PENDING_VISIT.getInfo());
            	} else {
            		visitor.setPhase(VisitorStatus.PENDING_APPROVAL.getInfo());
            	}
            	visitor.setUserId(userId);
            	visitor.setType(VisitorType.STAFF.getInfo());
            	visitor.setCreateBy(appoint.getCreateBy());
                list.add(visitor);
            }
            if (appoint.getGuestNo() > 0) {
            	for (int i = 0; i < appoint.getGuestNo(); i++) {
            		Visitor visitor = new Visitor();
                	visitor.setAppointmentId(appoint.getId());
                	if (PriorityStatus.URGENT.getInfo().equals(appoint.getUrgent())) {
                		visitor.setPhase(VisitorStatus.PENDING_VISIT.getInfo());
                	} else {
                		visitor.setPhase(VisitorStatus.PENDING_APPROVAL.getInfo());
                	}
                	visitor.setType(VisitorType.GUEST.getInfo());
                	visitor.setCreateBy(appoint.getCreateBy());
                    list.add(visitor);
            	}
            }
            if (list.size() > 0)
            {
            	visitorMapper.batchAppointVisitor(list);
            }
        }
    }
    
    private void updateAppointVisitor(Appoint appoint) {
		if (appoint != null && AppointStatus.CANCELLED.getInfo().equals(appoint.getAppStatus())) {
			Visitor visitor = new Visitor();
			visitor.setAppointmentId(appoint.getId());
			visitor.setPhase(VisitorStatus.CANCELLED.getInfo());
			visitor.setUpdateBy(appoint.getUpdateBy());
			
			visitorMapper.updateVisitorByAppointId(visitor);
		}
	}
}