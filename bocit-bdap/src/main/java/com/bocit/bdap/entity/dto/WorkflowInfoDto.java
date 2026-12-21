package com.bocit.bdap.entity.dto;

import lombok.Data;

import java.util.Date;
import java.util.List;

@Data
public class WorkflowInfoDto {
    private String name;
    private String category;
    private String createdBy;
    private String deploymentId;
    private String resourceName;
    private String diagramName;
    private String deploymentTime;
    private byte[] diagramBytes;
    private byte[] resourceBytes;
    private String status;
    private String assignee;
    private String check;
    private String executionId;
    private String processInstanceId;
    private boolean isCompleted;
    private String assignGroup;
    private List<String> roles;
    private String task;
    private String taskId;
    private String sourceTaskId;
    private String requestId;
    private String fingerprint;
    private String actor;
    private String department;
    private String operationState;


}
