package com.bocit.bdap.mapper;

import com.bocit.bdap.domain.BdapWorkflow;

import java.util.List;

/**
 * 数据层
 *
 * @author Yumin
 * @date 2021-06-03
 */
public interface BdapWorkflowMapper {
    /**
     * 查询信息
     *
     * @param id ID
     * @return 信息
     */
    public BdapWorkflow selectBdapWorkflowById(Integer id);

    public BdapWorkflow selectBdapWorkflowByDeployId(String deployId);

    /**
     * 查询列表
     *
     * @param bdapWorkflow 信息
     * @return 集合
     */
    public List<BdapWorkflow> selectBdapWorkflowList(BdapWorkflow bdapWorkflow);

    /**
     * 新增
     *
     * @param bdapWorkflow 信息
     * @return 结果
     */
    public int insertBdapWorkflow(BdapWorkflow bdapWorkflow);

    /**
     * 修改
     *
     * @param bdapWorkflow 信息
     * @return 结果
     */
    public int updateBdapWorkflow(BdapWorkflow bdapWorkflow);

    /**
     * 删除
     *
     * @param id ID
     * @return 结果
     */
    public int deleteBdapWorkflowById(Integer id);

    /**
     * 批量删除
     *
     * @param ids 需要删除的数据ID
     * @return 结果
     */
    public int deleteBdapWorkflowByIds(String[] ids);

}