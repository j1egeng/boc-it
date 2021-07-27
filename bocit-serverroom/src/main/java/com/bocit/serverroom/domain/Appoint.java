package com.bocit.serverroom.domain;

import java.util.Date;

import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;

import com.bocit.common.core.domain.BaseEntity;
import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * 表 srac_appoint
 * 
 * @author Yumin
 * @date 2019-05-14
 */
public class Appoint extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	private Integer id;
	private Long applicantId;
	@JsonFormat(pattern = "yyyy-MM-dd HH:mm")
	private Date intendedIn;
	@JsonFormat(pattern = "yyyy-MM-dd HH:mm")
	private Date intendedOut;
	private String purpose;
	private Integer guestNo;
	private String guestOrg;
	private String urgent;
	private Long actionOfficer;
	private String appStatus;
    /** Visiting Staff */
    private Long[] userIds;
    private String applicantName;
    private String officerName;
    private String actionRel;
    private String location;
	
    /** Confidential Declaration */
	private String confDeclaration;

	public void setId(Integer id) 
	{
		this.id = id;
	}

	public Integer getId() 
	{
		return id;
	}
	public void setApplicantId(Long applicantId) 
	{
		this.applicantId = applicantId;
	}

	public Long getApplicantId() 
	{
		return applicantId;
	}
	public void setIntendedIn(Date intendedIn) 
	{
		this.intendedIn = intendedIn;
	}

	public Date getIntendedIn() 
	{
		return intendedIn;
	}
	public void setIntendedOut(Date intendedOut) 
	{
		this.intendedOut = intendedOut;
	}

	public Date getIntendedOut() 
	{
		return intendedOut;
	}
	public void setPurpose(String purpose) 
	{
		this.purpose = purpose;
	}

	public String getPurpose() 
	{
		return purpose;
	}
	public void setGuestNo(Integer guestNo) 
	{
		this.guestNo = guestNo;
	}

	public Integer getGuestNo() 
	{
		return guestNo;
	}
	public void setGuestOrg(String guestOrg) 
	{
		this.guestOrg = guestOrg;
	}

	public String getGuestOrg() 
	{
		return guestOrg;
	}
	public void setUrgent(String urgent) 
	{
		this.urgent = urgent;
	}

	public String getUrgent() 
	{
		return urgent;
	}

	public Long getActionOfficer() {
		return actionOfficer;
	}

	public void setActionOfficer(Long actionOfficer) {
		this.actionOfficer = actionOfficer;
	}

	public String getConfDeclaration() {
		return confDeclaration;
	}

	public void setConfDeclaration(String confDeclaration) {
		this.confDeclaration = confDeclaration;
	}
	
    public String getAppStatus() {
		return appStatus;
	}

	public void setAppStatus(String appStatus) {
		this.appStatus = appStatus;
	}

	public Long[] getUserIds() {
		return userIds;
	}

	public void setUserIds(Long[] userIds) {
		this.userIds = userIds;
	}
	
	public String getApplicantName() {
		return applicantName;
	}

	public void setApplicantName(String applicantName) {
		this.applicantName = applicantName;
	}

	public String getOfficerName() {
		return officerName;
	}

	public void setOfficerName(String officerName) {
		this.officerName = officerName;
	}
	
	public String getActionRel() {
		return actionRel;
	}

	public void setActionRel(String actionRel) {
		this.actionRel = actionRel;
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
            .append("applicantId", getApplicantId())
            .append("intendedIn", getIntendedIn())
            .append("intendedOut", getIntendedOut())
            .append("purpose", getPurpose())
            .append("guestNo", getGuestNo())
            .append("guestOrg", getGuestOrg())
            .append("urgent", getUrgent())
            .append("actionOfficer", getActionOfficer())
            .append("appStatus", getAppStatus())
            .append("createBy", getCreateBy())
            .append("createTime", getCreateTime())
            .append("updateBy", getUpdateBy())
            .append("updateTime", getUpdateTime())
            .append("officerName", getOfficerName())
            .append("applicantName", getApplicantName())
            .append("actionRel", getActionRel())
            .toString();
    }
}