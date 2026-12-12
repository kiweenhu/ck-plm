import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'
import { readFileSync, existsSync, statSync, createReadStream, mkdirSync, copyFileSync } from 'fs'

const pkg = JSON.parse(readFileSync(path.resolve(__dirname, 'package.json'), 'utf-8'))

/**
 * 把仓库根 docs/ 下的文档挂到前端静态路径 /docs/ 下，供「使用说明」弹窗 iframe 直接引用。
 *
 * <p>dev 用中间件直接读 docs（不复制）；build 时复制进 dist/docs 交给静态服务器。
 * 文档只在 docs/ 里存一份 —— 复制一份到 public/ 会立刻出现"改了 md 忘了同步 html"的漂移。
 */
const DOCS_DIR = path.resolve(__dirname, '../docs')
const DOC_FILES = ['ck-plm-user-guide.html']

function docsPlugin() {
  return {
    name: 'ckplm-docs',
    configureServer(server) {
      server.middlewares.use((req, res, next) => {
        if (!req.url || !req.url.startsWith('/docs/')) return next()
        const rel = decodeURIComponent(req.url.split('?')[0].slice('/docs/'.length))
        const file = path.resolve(DOCS_DIR, rel)
        if (!file.startsWith(DOCS_DIR) || !existsSync(file) || !statSync(file).isFile()) return next()
        res.setHeader('Content-Type',
          file.endsWith('.html') ? 'text/html; charset=utf-8' : 'application/octet-stream')
        createReadStream(file).pipe(res)
      })
    },
    closeBundle() {
      const outDir = path.resolve(__dirname, 'dist/docs')
      mkdirSync(outDir, { recursive: true })
      DOC_FILES.forEach((name) => {
        const src = path.resolve(DOCS_DIR, name)
        // docs/ 不进版本库（.gitignore 排除），新克隆的仓库里没有这些文档 ——
        // 跳过而不是让 copyFileSync 抛 ENOENT 把整个构建搞失败。
        // 「使用说明」入口届时指向 404，但不影响其余功能。
        if (!existsSync(src)) {
          console.warn(`[ckplm-docs] 跳过缺失文档（docs/ 未入库）: docs/${name}`)
          return
        }
        copyFileSync(src, path.resolve(outDir, name))
        // 只带这份 html 真正引用的 images/ 图片：docs/images 里还有几十张架构图，
        // 整目录复制会白白多出 10MB 静态资源
        const html = readFileSync(src, 'utf-8')
        const assets = [...html.matchAll(/src="(images\/[^"]+)"/g)].map(m => m[1])
        assets.forEach((rel) => {
          const from = path.resolve(DOCS_DIR, rel)
          if (!existsSync(from) || !statSync(from).isFile()) return
          const to = path.resolve(outDir, rel)
          mkdirSync(path.dirname(to), { recursive: true })
          copyFileSync(from, to)
        })
      })
    }
  }
}

/**
 * 版本号以 package.json 为准，界面（登录页 / 关于）用 __APP_VERSION__ 引用。
 *
 * <p>发版流程：先改 package.json + CHANGELOG，确认无误后再打同版本 git tag。
 * 旧逻辑反过来以 git tag 为准，导致本地已经把 package.json 提到 0.4.0、
 * 但 tag 还是 v0.3.6 时，界面仍显示旧版本；现在 package.json 是唯一版本源。
 */
function resolveAppVersion() {
  return pkg.version
}

/**
 * 界面展示用的版本号：去掉结尾的 `.0` 补位段。
 *
 * <p>package.json 保持标准三段式（如 5.0.0，npm/发版工具要求合法 semver），
 * 但「关于」弹窗与登录页这类展示位读的是主.次版本 —— 5.0.0 显示为 v5.0，
 * 5.0.1 仍原样显示 v5.0.1。
 */
const appVersion = resolveAppVersion().replace(/\.0$/, '')

export default defineConfig({
  plugins: [vue(), docsPlugin()],
  define: {
    __APP_VERSION__: JSON.stringify(appVersion)
  },
  resolve: {
    alias: {
      '@': path.resolve(__dirname, 'src'),
      // 流程设计器分层（见 docs/ck-plm-flow-designer-spec.md §2.2）
      '@flow-dsl-core': path.resolve(__dirname, 'src/flow-designer/dsl-core'),
      '@flow-canvas': path.resolve(__dirname, 'src/flow-designer/canvas'),
      '@flow-compiler': path.resolve(__dirname, 'src/flow-designer/bpmn-compiler'),
      '@flow-app': path.resolve(__dirname, 'src/flow-designer/app')
    }
  },
  server: {
    host: '0.0.0.0',
    port: 8080,
    proxy: {
      '/api': {
        target: 'http://localhost:8082',
        changeOrigin: true,
        timeout: 60000,
      },
      // 代理文件资源请求（路径格式：/{tenantOid}/{category}/{fileName}）
      '^/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/': {
        target: 'http://localhost:8082',
        changeOrigin: true,
      }
    }
  },
  // 只有「懒加载路由」才会用到的重依赖，必须提前声明预构建。
  // 否则 Vite 要等到第一次真正进入该路由时才发现它们 → 中途重新预构建 → 强制整页 reload；
  // 这个窗口里页面会表现为「内容区空白 + 大量模块加载失败错误」，极易被误判为业务缺陷。
  optimizeDeps: {
    include: [
      '@antv/x6',
      '@antv/x6-plugin-snapline',
      '@antv/x6-plugin-selection',
      '@antv/x6-plugin-keyboard',
      'zod'
    ]
  }
})
