package com.bocit.serverroom.domain;

import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;
import com.bocit.common.enums.VisitorType;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.util.Date;

/**
 * 表 srac_visitor
 * 
 * @author Yumin
 * @date 2019-05-14
 */
public class Visitor extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	private Integer id;
	private Integer appointmentId;
	private String type;
	private String phase;
	private Long userId;
	private String guestName;
	private String guestId;
	private String guestContact;
    /** Confidential Declaration */
	private String confDeclaration;
	@JsonFormat(pattern = "yyyy-MM-dd HH:mm")
	private Date actualIn;
	@JsonFormat(pattern = "yyyy-MM-dd HH:mm")
	private Date actualOut;
	private String officerName;
	private String departmentName;
	private String staffName;
	private String information;
	@JsonFormat(pattern = "yyyy-MM-dd HH:mm")
	private Date intendedIn;
	@JsonFormat(pattern = "yyyy-MM-dd HH:mm")
	private Date intendedOut;
	private String guestOrg;
	private String urgent;
	private String location;
	
	public void setId(Integer id) 
	{
		this.id = id;
	}

	public Integer getId() 
	{
		return id;
	}
	public void setAppointmentId(Integer appointmentId) 
	{
		this.appointmentId = appointmentId;
	}

	public Integer getAppointmentId() 
	{
		return appointmentId;
	}
	public void setType(String type) 
	{
		this.type = type;
	}

	public String getType() 
	{
		return type;
	}
	public void setPhase(String phase) 
	{
		this.phase = phase;
	}

	public String getPhase() 
	{
		return phase;
	}
	
	public Long getUserId() {
		return userId;
	}
	
	public void setUserId(Long userId) {
		this.userId = userId;
	}

	public void setGuestName(String guestName) 
	{
		this.guestName = guestName;
	}

	public String getGuestName() 
	{
		if (this.userId != null) {
			return staffName;
		} else {
			return guestName;
		}
	}
	public void setGuestId(String guestId) 
	{
		this.guestId = guestId;
	}

	public String getGuestId() 
	{
		return guestId;
	}
	public void setGuestContact(String guestContact) 
	{
		this.guestContact = guestContact;
	}

	public String getGuestContact() 
	{
		return guestContact;
	}
	
	public String getConfDeclaration() {
		return confDeclaration;
	}

	public void setConfDeclaration(String confDeclaration) {
		this.confDeclaration = confDeclaration;
	}
	
    public Date getActualIn() {
		return actualIn;
	}

	public void setActualIn(Date actualIn) {
		this.actualIn = actualIn;
	}

	public Date getActualOut() {
		return actualOut;
	}

	public void setActualOut(Date actualOut) {
		this.actualOut = actualOut;
	}
	
	public String getOfficerName() {
		return officerName;
	}

	public void setOfficerName(String officerName) {
		this.officerName = officerName;
	}

	public String getDepartmentName() {
		return departmentName;
	}

	public void setDepartmentName(String departmentName) {
		this.departmentName = departmentName;
	}

	public String getInformation() {
		if (VisitorType.GUEST.getInfo().equals(type)) {
			if (this.guestId != null) {
				information = "ID: " + this.guestId + " No: " + this.guestContact;
			}
		} else {
			information = departmentName;
		}
		return information;
	}

	public void setInformation(String information) {
		this.information = information;
	}
	
	public String getStaffName() {
		return staffName;
	}

	public void setStaffName(String staffName) {
		this.staffName = staffName;
	}
	
	public Date getIntendedIn() {
		return intendedIn;
	}

	public void setIntendedIn(Date intendedIn) {
		this.intendedIn = intendedIn;
	}
	
	public Date getIntendedOut() {
		return intendedOut;
	}

	public void setIntendedOut(Date intendedOut) {
		this.intendedOut = intendedOut;
	}

	public String getGuestOrg() {
		if (VisitorType.STAFF.getInfo().equals(this.getType())) {
			return getDepartmentName();
		} else {
			return guestOrg;
		}
	}

	public void setGuestOrg(String guestOrg) {
		this.guestOrg = guestOrg;
	}

	public String getUrgent() {
		return urgent;
	}

	public void setUrgent(String urgent) {
		this.urgent = urgent;
	}

	public String getLocation() {
		return location;
	}

	public void setLocation(String location) {
		this.location = location;
	}

	public String toString() {
        return new ToStringBuilder(this,ToStringStyle.MULTI_LINE_STYLE)
                .append("id", getId())
                .append("appointmentId", getAppointmentId())
                .append("type", getType())
                .append("phase", getPhase())
                .append("userId", getUserId())
                .append("guestName", getGuestName())
                .append("guestId", getGuestId())
                .append("guestContact", getGuestContact())
                .append("actualIn", getActualIn())
                .append("actualOut", getActualOut())
                .append("intendedIn", getIntendedIn())
                .append("intendedOut", getIntendedOut())
                .append("urgent", getUrgent())
                .append("guestOrg", getGuestOrg())
                .append("officerName", getOfficerName())
                .append("staffName", getStaffName())
                .append("location", getLocation())
                .append("createBy", getCreateBy())
                .append("createDate", getCreateTime())
                .append("updateBy", getUpdateBy())
                .append("updateDate", getUpdateTime())
                .toString();
    }

}