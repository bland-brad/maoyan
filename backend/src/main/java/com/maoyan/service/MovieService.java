package com.maoyan.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maoyan.dao.mapper.MovieMapper;
import com.maoyan.domain.model.po.MoviePO;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class MovieService {

    private final MovieMapper movieMapper;

    public MovieService(MovieMapper movieMapper) {
        this.movieMapper = movieMapper;
    }

    public record Card(Long id, String nm) {}

    public record Hot(List<Card> movieList, List<Long> movieIds) {}

    public Hot hot() {

        // 1. 构建查询条件
        QueryWrapper<MoviePO> filter = new QueryWrapper<>();

        filter.select("id", "nm")
            .eq("movie_status", 1)
            .eq("deleted", 0)
            .orderByAsc("sort_order", "id");

        // 2. 查询全部热映电影
        List<MoviePO> rows = movieMapper.selectList(filter);

        // 3. 创建两个集合
        List<Card> movieList = new ArrayList<>();
        List<Long> movieIds = new ArrayList<>();

        // 4. 遍历查询结果
        for (MoviePO movie : rows) {

            movieIds.add(movie.id);

            if (movieList.size() < 10) {
                movieList.add(new Card(movie.id, movie.nm));
            }
        }

        // 5. 返回组装好的结果
        return new Hot(movieList, movieIds);
    }
}
