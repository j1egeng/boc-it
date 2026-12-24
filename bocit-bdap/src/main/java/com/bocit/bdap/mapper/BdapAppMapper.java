package com.bocit.bdap.mapper;

import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Param;

import com.bocit.bdap.domain.BdapApp;
import com.bocit.bdap.service.OperationRecord;

/**
 * 数据层
 *
 * @author Yumin
 * @date 2021-04-23
 */
public interface BdapAppMapper {
    /**
     * 查询信息
     *
     * @param id ID
     * @return 信息
     */
    public BdapApp selectBdapAppById(Integer id);

    /**
     * 查询列表
     *
     * @param bdapApp 信息
     * @return 集合
     */
    public List<BdapApp> selectBdapAppList(BdapApp bdapApp);

    /**
     * 新增
     *
     * @param bdapApp 信息
     * @return 结果
     */
    public int insertBdapApp(BdapApp bdapApp);

    int reserveTask(BdapApp app);
    int saveTask(BdapApp app);
    OperationRecord findOperation(String requestId);
    void beginOperation(@Param("requestId") String requestId, @Param("actor") Long actor,
                        @Param("fingerprint") String fingerprint, @Param("action") String action,
                        @Param("taskId") String taskId, @Param("version") Integer version);
    String operationFingerprint(String requestId);
    Integer operationResult(String requestId);
    int finishOperation(@Param("requestId") String requestId, @Param("appId") Integer appId);
    int hasHistory(@Param("appId") Integer appId, @Param("dept") String dept,
                   @Param("roles") List<String> roles);

    /**
     * 删除
     *
     * @param id ID
     * @return 结果
     */
    public int deleteBdapAppById(Integer id);

    /**
     * 批量删除
     *
     * @param ids 需要删除的数据ID
     * @return 结果
     */
    public int deleteBdapAppByIds(String[] ids);

    /**
     * 查询列表
     *
     * @param id departmentId
     * @return 集合
     */
    public List<BdapApp> listApplicationByUserDeptId(Long id);

    public List<BdapApp> selectBdapAppByBizId(Integer bizId);

    /**
     * 查询列表
     *
     * @param id id status 状态
     * @return 集合
     */
    public List<BdapApp> listAppsByUserIdAppStatus(Long id, String status);

    public Integer countAppByDeptStatus(@Param("submittedDep") Long submittedDep, @Param("status") String status);


    public BdapApp selectBdapAppByInstanceId(String id);

    public List<BdapApp> listAppByAssignee(@Param("assignGroup") String assignGroup,
                                           @Param("roles") String[] roles,
                                           @Param("viewerId") Long viewerId);

    public long countAppByAssignee(@Param("assignGroup") String assignGroup,
                                   @Param("roles") String[] roles,
                                   @Param("viewerId") Long viewerId);

    public List<BdapApp> listAppByAssigneeDeferred(@Param("assignGroup") String assignGroup,
                                                   @Param("roles") String[] roles,
                                                   @Param("viewerId") Long viewerId,
                                                   @Param("asc") boolean asc,
                                                   @Param("offset") int offset,
                                                   @Param("pageSize") int pageSize);

    public List<BdapApp> listAppByOwner(@Param("assignGroup") String assignGroup, @Param("roles") String[] roles,
                                        @Param("viewerId") Long viewerId);

    public long countAppByOwner(@Param("assignGroup") String assignGroup, @Param("roles") String[] roles,
                                @Param("viewerId") Long viewerId);

    public List<BdapApp> listAppByOwnerDeferred(@Param("assignGroup") String assignGroup,
                                                @Param("roles") String[] roles,
                                                @Param("viewerId") Long viewerId,
                                                @Param("asc") boolean asc,
                                                @Param("offset") int offset,
                                                @Param("pageSize") int pageSize);

    public List<BdapApp> listProcessedApp(@Param("assignGroup") String assignGroup, @Param("roles") String[] roles);

    public long countProcessedApp(@Param("assignGroup") String assignGroup, @Param("roles") String[] roles);

    public List<BdapApp> listProcessedAppDeferred(@Param("assignGroup") String assignGroup,
                                                  @Param("roles") String[] roles,
                                                  @Param("asc") boolean asc,
                                                  @Param("offset") int offset,
                                                  @Param("pageSize") int pageSize);

    public String generateRefNo(Map<String, String> ref);


}
