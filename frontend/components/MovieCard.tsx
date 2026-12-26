'use client'

type MovieCardProps = {
  id: number
  nm: string
}

export default function MovieCard({ id, nm }: MovieCardProps) {

  function handleBuy() {
    alert('你选择了《' + nm + '》')
  }

  return (
    <article className="movie-card">

      <small>电影编号 {id}</small>

      <h2>{nm}</h2>

      <button
        type="button"
        className="buy-button"
        onClick={handleBuy}
        >
        立即购票
      </button>

    </article>
  )
}
