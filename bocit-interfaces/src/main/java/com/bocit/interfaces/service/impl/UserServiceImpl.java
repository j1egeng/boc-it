package com.bocit.interfaces.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import com.bocit.interfaces.entity.Person;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author Yumin
 * @since 2018-12-20
 */
@Service
public class UserServiceImpl implements com.bocit.interfaces.service.IUserService {
	
	private static final Logger logger = LoggerFactory.getLogger(UserServiceImpl.class);

	@Override
	public Person authenticate(String username, String encryptPass, String transactionUrl) {
		logger.debug("transactionUrl: " + transactionUrl);
		UriComponentsBuilder builder = UriComponentsBuilder
		    .fromUriString(transactionUrl)
		    // Add query parameter
		    .queryParam("user", username)
		    .queryParam("info", encryptPass);

		RestTemplate restTemplate = new RestTemplate();
		Person person = restTemplate.getForObject(builder.toUriString(), Person.class);
		
		logger.info("LDAP User: " + person);
		
		return person;
	}
	
	@Override
	public Person getUserInfo(String username, String transactionUrl) {
		//List<SysConfig> workflows = sysDataConfigLoader.get(SysUtils.WORKFLOW);
		
		//SysConfig getUserInfo = SysUtils.getWorkflow(workflows, SysUtils.USER_INFO);
		//SysConfig coreBocURL = SysUtils.getWorkflow(workflows, SysUtils.CORE_BOC_URL);
		//logger.debug("getUserInfo: " + getUserInfo);
		//logger.debug("coreBocURL: " + coreBocURL);
		//String transactionUrl = coreBocURL.getValue2() + getUserInfo.getValue2();
		logger.debug("transactionUrl: " + transactionUrl);
		UriComponentsBuilder builder = UriComponentsBuilder
		    .fromUriString(transactionUrl)
		    // Add query parameter
		    .queryParam("username", username);

		RestTemplate restTemplate = new RestTemplate();
		Person person = restTemplate.getForObject(builder.toUriString(), Person.class);
		
		logger.info("LDAP User: " + person);
		
		return person;
	}
	
	@Override
	public Person[] getUserInfoByDept(String dept, String transactionUrl) {
		UriComponentsBuilder builder = UriComponentsBuilder
		    .fromUriString(transactionUrl)
		    .queryParam("dept", dept);

		RestTemplate restTemplate = new RestTemplate();
		
		ResponseEntity<Person[]> responseEntity = restTemplate.getForEntity(builder.toUriString(), Person[].class);
		Person[] persons = responseEntity.getBody();
		
		return persons;
	}


}
