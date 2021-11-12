package com.bocit.bdap.entity.vo;

import java.util.Date;

import org.springframework.format.annotation.DateTimeFormat;

import lombok.Data;

@Data
public class BdapFormQnAnsVo
{	
	/** ID */
	private Long id;
	/** form ID */
	private Long formId;
	/** formQn ID */
	private Long formSecId;
	/** formSec ID */
	private Long formQnId;
	/** application ID */
	private Integer appId;
	/** attachment file ID */
	private Long fileId;
	/** question */
	private String qnName;
	/** answer */
	private String ansValue;
	/** sec sequence */
	private Integer secSeq;
	/** qn sequence */
	private Integer qnSeq;
	@DateTimeFormat(pattern = "MM-dd-yyyy HH:mm:ss")
	private Date createdTime;

	private String qnType;

	private String isAmendable;
}