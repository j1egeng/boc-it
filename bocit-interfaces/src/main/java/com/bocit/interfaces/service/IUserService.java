package com.bocit.interfaces.service;

import java.util.List;

import com.bocit.interfaces.entity.Person;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author Yumin
 * @since 2018-12-20
 */
public interface IUserService {
	
	public Person authenticate(String username, String encryptPass, String URL);
	
	public Person getUserInfo(String username, String URL);
	
	public Person[] getUserInfoByDept(String dept, String URL);

}
