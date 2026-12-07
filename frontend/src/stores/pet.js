/**
 * usePetStore —— 桌宠与日记业务联动的全局状态源（Pinia）
 *
 * 数据来源（都是现成接口，不需要后端新增）：
 *   /diary/list?startDate=今天&endDate=今天 → 今天是否写过 + 今天的情绪编号
 *   /statistics/my/overview                → currentStreak 连续打卡天数（后端权威算法，含「昨天也算」的宽容逻辑）
 *
 * 谁会更新这里：
 *   1. WebPet 挂载 / 窗口重新聚焦 / 页面重新可见时 refresh()
 *   2. WriteDiary、Diary 保存或删除后派发 window 事件 'diary-updated'，store 立刻同步
 *   3. 其它标签页改了 localStorage 开关时，storage 事件同步
 */
import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { getDiaryList, getMyOverview } from '../api'
import { useUserStore } from './user'

const LS_REMINDER = 'petReminderEnabled'   // 催写提醒开关（原「日记提醒」）
const LS_CHAT = 'petChatEnabled'           // 自动闲聊开关（与催写彻底分开）
const LS_HIDDEN = 'petHidden'

const ymd = (d = new Date()) =>
  `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`

const readLS = (k) => { try { return localStorage.getItem(k) } catch { return null } }
const writeLS = (k, v) => { try { localStorage.setItem(k, v) } catch { /* 隐私模式忽略 */ } }
const validEmotion = (v) => {
  const n = Number(v)
  return Number.isFinite(n) && n > 0 ? n : null
}

export const usePetStore = defineStore('pet', () => {
  const userStore = useUserStore()

  /* ================= state ================= */
  const wroteToday = ref(false)       // 今天是否有日记（含系统代记，口径与首页一致）
  const todayEmotion = ref(null)      // 今天的情绪编号 1~9
  const latestEmotion = ref(null)     // 最近一次情绪（统计接口返回）
  const streak = ref(0)               // 当前连续打卡天数
  const longestStreak = ref(0)
  const loaded = ref(false)
  // 三个开关各自独立持久化，互不牵连：
  //   催写提醒默认开 / 自动闲聊默认开 / 桌宠默认显示
  const reminderEnabled = ref(readLS(LS_REMINDER) !== '0')
  const chatEnabled = ref(readLS(LS_CHAT) !== '0')
  const hidden = ref(readLS(LS_HIDDEN) === '1')

  /* ================= getters ================= */
  const todayKey = computed(() => ymd())
  const hasRecord = computed(() => wroteToday.value || streak.value > 0)

  /* ================= actions ================= */

  /** 拉最新数据；userId 一律由后端从 token 取，前端不传 */
  async function refresh() {
    if (!userStore.isLoggedIn) { reset(); return }
    try {
      const day = ymd()
      const [diaryRes, overviewRes] = await Promise.all([
        getDiaryList({ page: 1, size: 20, startDate: day, endDate: day }).catch(() => null),
        getMyOverview().catch(() => null),
      ])

      if (diaryRes?.code === 200) {
        const list = diaryRes?.data?.records || []
        // 同一天可能有多篇（含无感代记），取最后写的一篇作为今天的心情
        const latest = [...list].sort((a, b) =>
          Number(b.diaryId || b.id || 0) - Number(a.diaryId || a.id || 0))[0]
        wroteToday.value = !!latest
        todayEmotion.value = validEmotion(latest?.emotion)
      }

      if (overviewRes?.code === 200) {
        const d = overviewRes.data || {}
        streak.value = Number(d.currentStreak) || 0
        longestStreak.value = Number(d.longestStreak) || 0
        latestEmotion.value = validEmotion(d.latestEmotion)
      }
    } finally {
      loaded.value = true
    }
  }

  /** 日记页写完/删除后调用：先本地即时反馈，再拉服务端权威数据 */
  function onDiaryChanged(detail = {}) {
    const isToday = !detail.diaryDate || String(detail.diaryDate).slice(0, 10) === ymd()
    if (isToday && detail.type !== 'deleted') {
      const emo = validEmotion(detail.emotion)
      if (emo) {
        wroteToday.value = true
        todayEmotion.value = emo
      }
    }
    refresh()
  }

  function reset() {
    wroteToday.value = false
    todayEmotion.value = null
    latestEmotion.value = null
    streak.value = 0
    longestStreak.value = 0
    loaded.value = true
  }

  function setReminder(v, persist = true) {
    reminderEnabled.value = !!v
    if (persist) writeLS(LS_REMINDER, reminderEnabled.value ? '1' : '0')
  }

  // 独立闲聊开关：关掉催写后宠物仍可偶尔陪聊，两者互不影响
  function setChat(v, persist = true) {
    chatEnabled.value = !!v
    if (persist) writeLS(LS_CHAT, chatEnabled.value ? '1' : '0')
  }

  function setHidden(v, persist = true) {
    hidden.value = !!v
    if (persist) writeLS(LS_HIDDEN, hidden.value ? '1' : '0')
  }

  return {
    // state
    wroteToday, todayEmotion, latestEmotion, streak, longestStreak, loaded,
    reminderEnabled, chatEnabled, hidden,
    // getters
    todayKey, hasRecord,
    // actions
    refresh, onDiaryChanged, reset, setReminder, setChat, setHidden,
  }
})

/** 在 main.js 里调用一次：挂全局事件，让桌宠和数据变化保持同步 */
export function initPetSync() {
  if (typeof window === 'undefined') return
  const store = usePetStore()

  window.addEventListener('diary-updated', (e) => store.onDiaryChanged(e.detail || {}))
  window.addEventListener('storage', (e) => {
    if (e.key === LS_REMINDER) store.setReminder(e.newValue !== '0', false)
    if (e.key === LS_CHAT) store.setChat(e.newValue !== '0', false)
    if (e.key === LS_HIDDEN) store.setHidden(e.newValue === '1', false)
    if (e.key === 'token' || e.key === 'userInfo') store.refresh()
  })
  window.addEventListener('focus', () => store.refresh())
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) store.refresh()
  })
}
