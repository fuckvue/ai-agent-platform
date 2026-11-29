package com.kawa.qo;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * 通用的查询对象
 */
@Getter
@Setter
@NoArgsConstructor
public class QueryObject {

    private String keyword;
    private Integer current = 1;
    private Integer size = 10;

    public QueryObject(Integer current, Integer size) {
        this.current = current;
        this.size = size;
    }

    /** 兼容前端写法 currentPage */
    public void setCurrentPage(Integer currentPage) {
        if (currentPage != null && currentPage > 0) {
            this.current = currentPage;
        }
    }

    /** 兼容前端写法 pageSize */
    public void setPageSize(Integer pageSize) {
        if (pageSize != null && pageSize > 0) {
            this.size = pageSize;
        }
    }

    public Integer getOffset() {
        return (current - 1) * size;
    }
}
