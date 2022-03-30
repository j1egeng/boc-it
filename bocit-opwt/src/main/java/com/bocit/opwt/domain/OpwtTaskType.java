package com.bocit.opwt.domain;

import lombok.Data;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;
import java.util.Date;

/**
 * 表 opwt_task_type
 * 
 * @author Yumin
 * @date 2021-07-15
 */
@Data
public class OpwtTaskType extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	/** $column.columnComment */
	private Integer id;
	/** $column.columnComment */
	private Integer version;
	/** $column.columnComment */
	private String title;
	/** $column.columnComment */
	private String status;
	/** $column.columnComment */
	private String createdBy;
	/** $column.columnComment */
	private Date createdTime;
	/** $column.columnComment */
	private String updatedBy;
	/** $column.columnComment */
	private Date updatedTime;

	private String assign;
	private boolean checkerReq;

    public String toString() {
        return new ToStringBuilder(this,ToStringStyle.MULTI_LINE_STYLE)
            .append("id", getId())
            .append("version", getVersion())
            .append("title", getTitle())
            .append("status", getStatus())
            .append("createdBy", getCreatedBy())
            .append("createdTime", getCreatedTime())
            .append("updatedBy", getUpdatedBy())
            .append("updatedTime", getUpdatedTime())
            .toString();
    }

}