package com.bocit.opwt.domain;

import java.util.List;

import com.bocit.opwt.entity.vo.OpwtAppTaskVo;

import lombok.Data;

@Data
public class OpwtAppTaskList {

	private Integer id;

	private Integer appId;
	
	private List<OpwtAppTaskVo> opwtAppTaskVoList;
}
