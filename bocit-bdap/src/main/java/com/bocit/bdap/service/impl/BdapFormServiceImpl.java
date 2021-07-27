package com.bocit.bdap.service.impl;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.MapKey;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.bocit.bdap.domain.BdapForm;
import com.bocit.bdap.mapper.BdapFormMapper;
import com.bocit.bdap.service.IBdapFormService;
import com.bocit.common.core.domain.Ztree;
import com.bocit.common.core.text.Convert;
import com.bocit.common.utils.StringUtils;
import com.bocit.system.domain.SysMenu;

/**
 *  服务层实现
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Service
public class BdapFormServiceImpl implements IBdapFormService 
{
	@Autowired
	private BdapFormMapper bdapFormMapper;

	/**
     * 查询信息
     * 
     * @param id ID
     * @return 信息
     */
    @Override
	public BdapForm selectBdapFormById(Long id)
	{
	    return bdapFormMapper.selectBdapFormById(id);
	}
	
	/**
     * 查询列表
     * 
     * @param bdapForm 信息
     * @return 集合
     */
	@Override
	public List<BdapForm> selectBdapFormList(BdapForm bdapForm)
	{
	    return bdapFormMapper.selectBdapFormList(bdapForm);
	}
	
    /**
     * 查询菜单集合
     * 
     * @return 所有菜单信息
     */
    @Override
    public List<BdapForm> selectBdapFormAll()
    {
        return bdapFormMapper.selectBdapFormAll();
    }
    
    /**
     * 新增
     * 
     * @param bdapForm 信息
     * @return 结果
     */
	@Override
	public int insertBdapForm(BdapForm bdapForm)
	{
	    return bdapFormMapper.insertBdapForm(bdapForm);
	}
	
	/**
     * 修改
     * 
     * @param bdapForm 信息
     * @return 结果
     */
	@Override
	public int updateBdapForm(BdapForm bdapForm)
	{
	    return bdapFormMapper.updateBdapForm(bdapForm);
	}

	/**
     * 删除对象
     * 
     * @param ids 需要删除的数据ID
     * @return 结果
     */
	@Override
	public int deleteBdapFormByIds(String ids)
	{
		return bdapFormMapper.deleteBdapFormByIds(Convert.toStrArray(ids));
	}
	
    /**
     * 查询所有表单
     * 
     * @return 表单列表
     */
    @Override
    public List<Ztree> formTreeData()
    {
        List<BdapForm> formList = bdapFormMapper.selectBdapFormAll();
        List<Ztree> ztrees = initZtree(formList);
        return ztrees;
    }
    
    /**
     * 对象转菜单树
     * 
     * @param menuList 菜单列表
     * @return 树结构列表
     */
    public List<Ztree> initZtree(List<BdapForm> formList)
    {
        return initZtree(formList, null, false);
    }
    

    /**
     * 对象转菜单树
     * 
     * @param menuList 菜单列表
     * @param roleMenuList 角色已存在菜单列表
     * @param permsFlag 是否需要显示权限标识
     * @return 树结构列表
     */
    public List<Ztree> initZtree(List<BdapForm> formList, List<String> roleFormList, boolean permsFlag)
    {
        List<Ztree> ztrees = new ArrayList<Ztree>();
        boolean isCheck = StringUtils.isNotNull(roleFormList);
        for (BdapForm form : formList)
        {
            Ztree ztree = new Ztree();
            ztree.setId(form.getId());
            ztree.setpId(form.getParentId());
            ztree.setName(transFormName(form, roleFormList, permsFlag));
            ztree.setTitle(form.getName());
            if (isCheck)
            {
                ztree.setChecked(roleFormList.contains(form.getId() + form.getPerms()));
            }
            ztrees.add(ztree);
        }
        return ztrees;
    }
    
    public String transFormName(BdapForm form, List<String> roleFormList, boolean permsFlag)
    {
        StringBuffer sb = new StringBuffer();
        sb.append(form.getName());
        if (permsFlag)
        {
            sb.append("<font color=\"#888\">&nbsp;&nbsp;&nbsp;" + form.getPerms() + "</font>");
        }
        return sb.toString();
    }

	@Override
	public List<Map<Long, String>> listBdapFormName() {
		return bdapFormMapper.listBdapFormName();
	}
	
}