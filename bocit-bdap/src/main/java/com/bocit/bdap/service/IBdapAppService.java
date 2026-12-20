package com.bocit.bdap.service;

import java.util.List;

import com.bocit.common.core.domain.AjaxResult;
import com.bocit.common.core.page.PageDomain;
import org.apache.ibatis.annotations.Param;

import com.bocit.bdap.domain.BdapApp;

/**
 * 服务层
 *
 * @author Yumin
 * @date 2021-04-23
 */
public interface IBdapAppService {
    /**
     * 查询信息
     *
     * @param id ID
     * @return 信息
     */
    public BdapApp selectBdapAppById(Integer id);

    public BdapApp selectBdapAppByInstanceId(String id);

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

    /**
     * 修改
     *
     * @param bdapApp 信息
     * @return 结果
     */
    public int updateBdapApp(BdapApp bdapApp);

    /**
     * 删除信息
     *
     * @param ids 需要删除的数据ID
     * @return 结果
     */
    public int deleteBdapAppByIds(String ids);

    /**
     * 查询列表
     *
     * @param id id
     * @return 集合
     */
    public List<BdapApp> listApplicationByUserDeptId(Long userDeptId);

    /**
     * 查询列表
     *
     * @param id id status 状态
     * @return 集合
     */
    public List<BdapApp> listAppsByUserIdAppStatus(Long id, String status);

    public Integer countAppByDeptStatus(@Param("submittedDep") Long submittedDep, @Param("status") String status);

    public List<BdapApp> listAppByAssignee(PageDomain page);

    public List<BdapApp> listAppByOwner(PageDomain page);

    public List<BdapApp> listProcessedApp(PageDomain page);

    public AjaxResult processAppByIds(String ids, String actionStatus);

    public String getRefNo();

    public List<BdapApp> selectBdapAppByBizId(Integer bizId);

}
