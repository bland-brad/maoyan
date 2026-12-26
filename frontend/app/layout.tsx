import './style.css'
import Link from 'next/link'
export default function RootLayout({
  children,
}: {
  children: React.ReactNode
}) {
  return (
    <html lang="zh-CN">
      <body>
        <header>光影影院</header>

        <nav>
          <Link href="/">首页</Link>
          {' | '}
          <Link href="/about">关于影院</Link>
        </nav>

        <label>
          想看的电影 <input />
        </label>

        <main>{children}</main>
      </body>
    </html>
  )
}
