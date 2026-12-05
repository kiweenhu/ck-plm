import { ref } from 'vue'
import { listCapabilities } from '@/api'

/**
 * 本租户已启用的能力码 —— `ck_tenant_capability` 这张账本的读侧。
 *
 * 口径（与装包报告一致）：
 *  · 账本里只有"包里声明了、且平台已实现"的能力 —— 所以这里的 code 天然不会假就绪；
 *  · `enabled=false` 的行（管理员手动关闭）不算启用；
 *  · 取不到（未装包 / 接口异常）→ 按"未启用"处理：宁可不显示入口，也不要点了发现什么都没有。
 *
 * 模块级单例：多个组件共用同一次请求。用法：
 *   const { load, has } = useCapabilities()
 *   onMounted(load)
 *   <section v-if="has('DELIVERABLE_MANAGEMENT')">…</section>
 */
const codes = ref(new Set())
/** 是否成功拿到过非空账本（失败 / 空账本保持 false，供内部退避重试判断） */
const loaded = ref(false)
let pending = null

/**
 * 退避重试：后端重启窗口可能明显超过 3 秒（Spring Boot 启动 ~8s），旧版只重试一次，
 * 用户仍会看到「交付件 / 阶段门 / 整机视图」整批消失，只能 F5。
 * 2s + 4s + 8s + 16s = 30s，覆盖本地重启与装包写账本的瞬态窗口。
 */
const RETRY_DELAYS = [2000, 4000, 8000, 16000]
let retryIndex = 0
let retryTimer = null
/** scheduleRetry 在模块作用域，load 在 useCapabilities() 内 —— 用这个引用桥接 */
let retryLoad = null

function clearRetry() {
  if (retryTimer) {
    clearTimeout(retryTimer)
    retryTimer = null
  }
  retryIndex = 0
}

function scheduleRetry() {
  if (retryTimer || retryIndex >= RETRY_DELAYS.length) return
  const delay = RETRY_DELAYS[retryIndex++]
  retryTimer = setTimeout(() => {
    retryTimer = null
    if (retryLoad) retryLoad()
  }, delay)
}

export function useCapabilities() {
  /**
   * 拉取一次（幂等：并发调用共享同一个 Promise；失败与空账本不缓存，并自动退避重试）。
   *
   * 原实现把 Promise 存进 pending 后**永不清理** —— 首次请求若失败（后端重启窗口、
   * 装包正写账本时的瞬态、网络抖动），codes 永久为空集，界面把所有受能力控制的入口
   * 全藏掉，只能整页刷新。后来只加了一次 3 秒重试，但 Spring Boot 本地启动常要 8 秒，
   * 仍然会出现「交付件 / 阶段门 / 检查规则 / 整机视图」集体消失。
   *
   * 现在：只有拿到**非空**账本才认账并清掉退避；请求失败、响应异常、以及 200 但空数组
   * （登录/租户上下文尚未就绪的瞬态）都会清 pending，并按 2/4/8/16 秒退避重试。
   */
  function load() {
    if (!pending) {
      pending = listCapabilities()
        .then((res) => {
          const ok = res?.code === 200 && Array.isArray(res.data)
          const enabled = ok
            ? res.data.filter((c) => c && c.enabled !== false && c.capabilityCode)
            : []
          if (enabled.length) {
            codes.value = new Set(enabled.map((c) => c.capabilityCode))
            loaded.value = true
            clearRetry()
          } else {
            pending = null
            scheduleRetry()
          }
        })
        .catch(() => {
          pending = null
          scheduleRetry()
        })
    }
    return pending
  }

  /** 是否启用了某能力码（模板里直接调用，随 codes 变化自动重渲染） */
  function has(code) {
    return !!code && codes.value.has(code)
  }

  retryLoad = load
  return { codes, loaded, load, has }
}
