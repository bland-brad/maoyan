# 05 · 用 React 画出首页的 8 张卡片

[全书目录](README.md) · [上一章](04-movies.md) · [下一章](06-detail.md)

**本章结果**　在浏览器中看到 8 张电影卡片。只改一个数字，就能让第 9 部出现，同时保持接口响应不变。先确认第 4 章接口可用。

## 1. 从空目录建立前端

React 用组件描述页面。Next.js 按目录约定把 `app/page.tsx` 映射到首页，把 `app/layout.tsx` 作为所有页面的外框。TypeScript 让编辑器知道电影的字段。对照 [app/page.tsx](../_references/Maoyan-Movie-System/frontend/src/app/page.tsx) 和 [HomeTab.tsx](../_references/Maoyan-Movie-System/frontend/src/components/HomeTab.tsx)，本章先去掉原版的其他标签页和并行请求。

在 C 执行 `mkdir -p frontend/app`。这些版本用于复现本机练习，只在回环地址运行。

**新建** `frontend/package.json`

```json
{
  "name": "ticket-lab",
  "private": true,
  "scripts": {
    "dev": "next dev -H 127.0.0.1 -p 3100",
    "build": "next build"
  },
  "dependencies": {
    "next": "14.2.35",
    "react": "18.3.1",
    "react-dom": "18.3.1"
  },
  "devDependencies": {
    "typescript": "5.9.3",
    "@types/node": "20.19.33",
    "@types/react": "18.3.28",
    "@types/react-dom": "18.3.7"
  }
}
```

**新建** `frontend/next.config.mjs`

```js
export default {
  async rewrites() {
    return ['/ajax', '/api'].map(prefix => ({
      source: prefix + '/:path*',
      destination: 'http://127.0.0.1:8091' + prefix + '/:path*'
    }))
  }
}
```

浏览器向 3100 发同源请求。Next.js 服务器负责把 `/ajax` 和 `/api` 开头的路径转到 8091。两端不用各存一份完整的服务器地址。对照 [next.config.mjs](../_references/Maoyan-Movie-System/frontend/next.config.mjs)，注意学习版的端口。

## 2. 让一个入口处理请求失败

**新建** `frontend/app/http.ts`

```ts
export async function api<T>(path: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = {}
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const res = await fetch(path, {
    method: body === undefined ? 'GET' : 'POST',
    headers,
    body: JSON.stringify(body),
    cache: 'no-store'
  })
  if (!res.ok) throw new Error('请求失败 ' + res.status + ' · ' + path)
  return res.json()
}
```

`api<Hot>` 中的 `Hot` 只约束编译时的用法，不能验证服务器实际返回的 JSON。`fetch` 收到 404 时也会返回响应对象，所以要检查 `ok`。本书所有成功接口都返回 JSON。后面传第二个参数时会发 POST。

## 3. 写外框和首页

第一次见 TSX 时，先读最外层的函数。函数参数就是父组件传来的数据，函数返回的是页面结构。标签里的 `{children}` 表示在这个位置插入子页面。花括号也可以写普通的 JavaScript 表达式，例如 `{m.nm}` 读取当前电影的名字。

**新建** `frontend/app/layout.tsx`

```tsx
import './style.css'

export default function Layout({ children }: { children: React.ReactNode }) {
  return <html lang="zh-CN"><body>
    <header><a href="/">光影影院</a></header>
    <main>{children}</main>
  </body></html>
}
```

**新建** `frontend/app/style.css`

```css
body { margin: auto; max-width: 850px; padding: 28px 18px;
  background: #f8f6f2; color: #22252c; font: 17px/1.65 system-ui; }
header, nav, form { display: flex; flex-wrap: wrap; gap: 14px; align-items: center; }
header { border-bottom: 1px solid #cdc9bf; padding-bottom: 16px; font-weight: bold; }
a { color: #9b321d; text-underline-offset: 4px; }
.grid { display: grid; grid-template-columns: repeat(auto-fit,minmax(158px,1fr)); gap: 16px; }
article { background: white; padding: 18px; border-radius: 10px; margin-bottom: 10px; }
small { display: block; color: #62646a; }
button, input, select { font: inherit; padding: 6px 12px; border: 1px solid #ccc; border-radius: 6px; }
button { background: #9b321d; color: white; cursor: pointer; }
button:disabled { background: #ddd; color: #505050; cursor: default; }
[role=alert] { color: #a12418; }
```

**新建** `frontend/app/page.tsx`

```tsx
'use client'
import { useEffect, useState } from 'react'
import { api } from './http'

type Hot = { movieList: {id: number, nm: string}[], movieIds: number[] }

export default function Home() {
  const [data, setData] = useState<Hot | null>(null)
  const [error, setError] = useState('')
  useEffect(() => {
    api<Hot>('/ajax/movieOnInfoList').then(setData)
      .catch(e => setError(e.message))
  }, [])
  if (error) return <p role="alert">{error}</p>
  if (!data) return <p>正在读取电影…</p>
  const cards = data.movieList.slice(0, 8)
  return <>
    <h1>正在热映</h1>
    <p>共 {data.movieIds.length} 部 · 接口首批 {data.movieList.length} 部 · 展示 {cards.length} 部</p>
    <section className="grid">
      {cards.map(m => <article key={m.id}>
        <small>电影编号 {m.id}</small>
        <a href={'/movie/' + m.id}>{m.nm}</a>
      </article>)}
    </section>
  </>
}
```

第一次渲染时数据是 `null`。组件挂载后 `useEffect` 发请求，`then(setData)` 保存结果，React 再按新数据渲染。`slice(0, 8)` 返回新数组，`map` 把每一项变成卡片。`key` 用稳定的电影编号。详情链接在下一章接通。

## 4. 自己证明第九部去哪了

在 B 执行，首次启动会生成 `tsconfig.json` 和 `next-env.d.ts`。

```bash
(cd frontend && npm install && npm run dev)
```

打开 [首页](http://127.0.0.1:3100/)，在开发者工具的 Network 中搜索 `movieOnInfoList`。刷新页面，点 Response，在 `movieList` 中找《最后的守护》。页面顶端应是 **25 / 10 / 8**。把 `slice(0, 8)` 改成 `slice(0, 9)`，刷新后检查第九部和数字 **25 / 10 / 9**。做完恢复为 8。

**常见卡点**　页面显示 500 或代理连接失败时，在 C 依次请求 `curl http://127.0.0.1:8091/ping` 和 `curl http://127.0.0.1:3100/ajax/movieOnInfoList`。第一条失败先看 Java，第二条失败检查代理并重启 B。开发模式可能重复执行读取操作，别把下单放在挂载时自动执行。

**练习**　把 8 改成 12，为什么最多仍是 10？再做第 4 章的 6 部电影实验，预期 **6 / 6 / 6**。恢复源码和种子数据再继续。

<details>
<summary>做完再看 · 自测提示</summary>

在浏览器对只有 10 个元素的数组执行 `slice(0, 12)` 仍只有 10 个。要让第 11 部也显示，需要调整前端上限，并让后端提供第 11 部的卡片数据。

</details>

---

下一章 · [用电影编号打开详情页](06-detail.md)
