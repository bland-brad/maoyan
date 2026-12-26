'use client'

import { useEffect, useState } from 'react'
import { api } from './http'
import MovieCard from '../components/MovieCard'

type Movie = {
  id: number
  nm: string
}

type Hot = {
  movieList: Movie[]
  movieIds: number[]
}

export default function Home() {
  const [data, setData] = useState<Hot | null>(null)
  const [error, setError] = useState('')

  useEffect(() => {
    let ignore = false

    async function loadMovies() {
      try {
        const result = await api<Hot>('/ajax/movieOnInfoList')
        if (!ignore) setData(result)
      } catch (err) {
        if (!ignore) {
          setError(err instanceof Error ? err.message : '获取电影失败')
        }
      }
    }

    loadMovies()

    return () => {
      ignore = true
    }
  }, [])

  if (error) return <p role="alert">{error}</p>
  if (data === null) return <p role="status">正在加载热映电影…</p>
  if (data.movieList.length === 0) return <p>暂无热映电影</p>

  const cards = data.movieList.slice(0, 8)

  return (
    <>
      <h1>正在热映</h1>
      <p>
        共 {data.movieIds.length} 部 · 接口返回 {data.movieList.length} 部 · 首页展示 {cards.length} 部
      </p>

      <section className="movie-grid">
        {cards.map((movie) => (
          <MovieCard
            key={movie.id}
            id={movie.id}
            nm={movie.nm}
          />
        ))}
      </section>
    </>
  )
}
