package com.bocit.quartz.service.impl;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import javax.annotation.PostConstruct;

import org.apache.shiro.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.bocit.common.constant.AppointConstants;
import com.bocit.common.enums.ConfigKey;
import com.bocit.common.enums.RoleKey;
import com.bocit.common.enums.UserStatus;
import com.bocit.common.enums.UserType;
import com.bocit.framework.config.ShiroConfig;
import com.bocit.interfaces.entity.Person;
import com.bocit.interfaces.service.IUserService;
import com.bocit.quartz.service.ISysJobTaskService;
import com.bocit.system.domain.SysDept;
import com.bocit.system.domain.SysRole;
import com.bocit.system.domain.SysUser;
import com.bocit.system.service.ISysConfigService;
import com.bocit.system.service.ISysDeptService;
import com.bocit.system.service.ISysRoleService;
import com.bocit.system.service.ISysUserService;

/**
 * Job Tasks
 * 
 * @author Yumin
 */
@Service
public class SysJobTaskServiceImpl implements ISysJobTaskService
{
	private static final Logger log = LoggerFactory.getLogger(SysJobTaskServiceImpl.class);
			
	@Autowired
	IUserService userService;
	
	@Autowired
	ISysUserService sysUserService;
	
	@Autowired
	ISysRoleService syRoleService;
	
	@Autowired
	ISysDeptService syDeptService;
	
	@Autowired
    private ISysConfigService configService;
	
	@Autowired
    private ShiroConfig config;
	
	@PostConstruct
	private void init() {
		SecurityUtils.setSecurityManager(config.getSecurityManger());
	}
	
	@Override
	public void syncCoreAccounts(String depts) {
		String url = configService.selectConfigByKey(ConfigKey.CORE_BOC_URL.getInfo()) + 
				configService.selectConfigByKey(ConfigKey.CORE_USER_INFO_DEPT_URI.getInfo());
    	
    	log.info("Call interface URL: {}", url);
    	List<Person> persons = new ArrayList<>(100);
    	
    	String[] deptList = depts.split(",");
    	
    	for (String d: deptList) {
    		log.info("Get LDAP account for: {}", d);
    		Person[] p = userService.getUserInfoByDept(d, url);
    		log.info("LDAP account size for {} is: {}", d, (p != null ? p.length : 0));
    		persons.addAll(Arrays.asList(p));
    	}
    	
    	log.info("Get All LDAP accounts size: {}", (persons != null ? persons.size() : 0));
    	
    	if (persons != null && persons.size() > 0) {
	    	SysUser user = new SysUser();
	    	user.setUserType(UserType.LDAP_ACCOUNT.getCode());
	    	List<SysUser> users = sysUserService.selectUserList(user);
	    	
	    	log.info("Current System LDAP accounts size: {}", (users != null ? users.size() : 0));
	    	
	    	List<SysRole> roles = getRequiredRolesForNewUser();
	    	
	    	log.info("Required Roles For New User: {}", roles);
	    	
	    	for (Person person : persons) {
	    		log.info("Person: {}", person);
	    		Optional<SysUser> sysUser = Optional.empty();
	    		
	    		if (users != null && users.size() > 0) {
	    			sysUser = users.stream()
	    				.filter(u -> u.getLoginName().equalsIgnoreCase(person.getAccountName()))
	    				.findFirst();
	    		}
	    		try {
		    		if (!sysUser.isPresent()) {
		    			SysDept dept = new SysDept();
		    	    	dept.setDeptName(person.getDepartment());
		    	    	
		    	    	Long deptId = syDeptService.selectDeptList(dept).get(0).getDeptId();
		    	    	
		    	    	log.info("Applicant Dept Name {} and ID {}", person.getDepartment(), deptId);
		    	    	log.info("Create Account for LAN ID: {}", person.getAccountName());
		    	    	log.info("Create Account for Name: {}", person.getDisplayName());
		    	    	
		    			SysUser newUser = new SysUser();
		    			newUser.setLoginName(person.getAccountName().toUpperCase());
		    			newUser.setStatus(UserStatus.OK.getCode());
		    			newUser.setUserType(UserType.LDAP_ACCOUNT.getCode());
		    			newUser.setUserName(person.getDisplayName());
		    			newUser.setRoleIds(roles.stream().map(r -> r.getRoleId()).toArray(Long[]::new));
		    			newUser.setPhonenumber(person.getIpPhone());
		    			newUser.setDeptId(deptId);
		    			newUser.setCreateBy(AppointConstants.SYSTEM_TASK);
		    			sysUserService.insertUser(newUser);
		    		}
	    		}
	    		catch (Exception e) {
					log.error(e.getMessage());
					continue;
				}
	    	}
    	}
	}

	private List<SysRole> getRequiredRolesForNewUser() {
		SysRole role = new SysRole();
    	role.setRoleKey(RoleKey.APPOINT_APPLICANT.getInfo());
    	
		return syRoleService.selectRoleList(role);
	}
}
