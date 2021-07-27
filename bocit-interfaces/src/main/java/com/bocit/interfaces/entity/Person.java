package com.bocit.interfaces.entity;

public class Person {

    private String distinguishedName;
    private String displayName;
    private String ipPhone;
    private String accountName;
    private String message;
    private String department;
    private String team;

    public Person() {
    }

    public Person(String distinguishedName, String displayName, String ipPhone, String sAMAccountName) {
        this.distinguishedName = distinguishedName;
        this.displayName = displayName;
        this.ipPhone = ipPhone;
        this.accountName = sAMAccountName;
    }

    public String getDistinguishedName() {
		return distinguishedName;
	}

	public void setDistinguishedName(String distinguishedName) {
		this.distinguishedName = distinguishedName;
	}

	public String getDisplayName() {
		return displayName;
	}

	public void setDisplayName(String displayName) {
		this.displayName = displayName;
	}

	public String getIpPhone() {
		return ipPhone;
	}

	public void setIpPhone(String ipPhone) {
		this.ipPhone = ipPhone;
	}

	public String getAccountName() {
		return accountName;
	}

	public void setAccountName(String accountName) {
		this.accountName = accountName;
	}

	public String getMessage() {
		return message;
	}

	public void setMessage(String message) {
		this.message = message;
	}

	public String getDepartment() {
		return department;
	}

	public void setDepartment(String department) {
		this.department = department;
	}

	public String getTeam() {
		return team;
	}

	public void setTeam(String team) {
		this.team = team;
	}

	@Override
	public String toString() {
		return "Person [distinguishedName=" + distinguishedName + ", displayName=" + displayName + ", ipPhone=" + ipPhone + ", accountName=" + accountName + ", message=" + message + ", department=" + department + ", team=" + team + "]";
	}

	
}
