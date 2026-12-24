package com.maoyan.provider;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maoyan.dao.mapper.MovieMapper;
import com.maoyan.domain.model.po.MoviePO;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class MovieCheck implements CommandLineRunner {

    private final MovieMapper movieMapper;

    public MovieCheck(MovieMapper movieMapper) {
        this.movieMapper = movieMapper;
    }

    @Override
    public void run(String... args) {

        // 1. 查询电影总数
        Long count = movieMapper.selectCount(null);
        System.out.println("电影总数 = " + count);

        // 2. 查询9号电影
        MoviePO movie = movieMapper.selectById(9L);
        System.out.println("9号电影 = " + movie.nm);

        // 3. 查询热映电影数量
        QueryWrapper<MoviePO> wrapper = new QueryWrapper<>();

        wrapper.eq("movie_status", 1)
            .eq("deleted", 0);

        Long hotCount = movieMapper.selectCount(wrapper);
        System.out.println("热映电影数量 = " + hotCount);
    }
}
