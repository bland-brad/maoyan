package com.maoyan.domain.model.po;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("movie")
    public class MoviePO {

        @TableId
        public Long id;

        public String nm;

        public String intro;

        public Integer movieStatus;

        public Integer deleted;

        public Integer sortOrder;
    }
