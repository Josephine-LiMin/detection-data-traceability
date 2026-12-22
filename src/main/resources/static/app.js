const token = () => crypto.randomUUID().slice(0, 8)
async function api(path, body) {
  const init =
    body === undefined
      ? {}
      : body instanceof FormData
        ? { method: "POST", body }
        : { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }
  const r = await fetch("/api/" + path, init)
  const text = await r.text(),
    result = text ? JSON.parse(text) : {}
  if (!r.ok) throw new Error(result.error || r.status)
  return result
}
Vue.createApp({
  data: () => ({
    roles: ["提交方", "接口管理员", "审核员"],
    role: "提交方",
    tab: 0,
    steps: ["批次接收", "字段匹配", "预检与退回", "入库与追溯"],
    states: {
      DRAFT: "待确认映射",
      READY: "待审核",
      RETURNED: "已退回",
      APPROVED: "已入库",
      REJECTED: "已终止",
    },
    methods: { exact: "精确字典", dice: "字符 Dice", bge: "BGE 语义", hybrid: "按需一维分布重排" },
    info: {},
    s: null,
    history: {},
    health: {},
    voltage: {},
    org: "教学中心",
    batch: "演示-001",
    example: "A_r1.csv",
    request: token(),
    source: "",
    file: null,
    method: "dice",
    mode: "all",
    alias: "",
    selected: [],
    comment: "",
    busy: false,
    error: "",
    amb: false,
    raw: false,
    only: false,
    focus: 0,
    start: Date.now(),
  }),
  computed: {
    c() {
      return this.s.check
    },
    active() {
      return ["DRAFT", "READY"].includes(this.s.state)
    },
    editable() {
      return this.active && this.role === this.roles[1] && !this.busy
    },
    review() {
      return this.active && this.role === this.roles[2] && !this.busy
    },
    next() {
      return {
        DRAFT: [1, "确认字段"],
        READY: [2, "审核本轮"],
        RETURNED: [0, "上传更正"],
        APPROVED: [3, "查看追溯"],
        REJECTED: [3, "查看记录"],
      }[this.s.state]
    },
    lastComment() {
      return JSON.parse(this.history.events.at(-1).detail).意见
    },
    preview() {
      return this.raw
        ? this.s.sheet.rows.map((data, i) => ({ num: i + 2, data }))
        : this.c.entries.map((e) => ({ num: e.row, data: this.info.fields.map((f) => e.values[f.id]) }))
    },
    stats() {
      let edit = 0,
        clear = 0,
        add = 0,
        confirm = 0,
        back = 0,
        ms = 0
      for (const e of this.history.events) {
        const d = JSON.parse(e.detail)
        ms += d.操作毫秒 || 0
        if (e.op === "edit")
          d.新映射.forEach((v, i) => {
            let old = d.原映射[i]
            if (old !== v) {
              if (!old) add++
              else if (!v) clear++
              else edit++
            }
          })
        if (e.op === "confirm") confirm++
        if (e.op === "return") back++
      }
      return (
        "改选 " +
        edit +
        " · 清空 " +
        clear +
        " · 补选 " +
        add +
        " · 确认 " +
        confirm +
        " · 退回 " +
        back +
        "　人工等待与操作 " +
        (ms / 1000).toFixed(1) +
        " s"
      )
    },
  },
  methods: {
    semantic(k) {
      return ["bge", "hybrid"].includes(k)
    },
    name(id) {
      return this.info.fields.find((x) => x.id === id)?.name || "无对应"
    },
    problem(n) {
      return this.c.issues.some((i) => Number(i.cell.match(/\d+/)[0]) === n || i.related === n)
    },
    async run(fn) {
      if (this.busy) return
      this.busy = true
      this.error = ""
      try {
        await fn()
      } catch (e) {
        this.error = e.message
        window.scrollTo(0, 0)
      } finally {
        this.busy = false
      }
    },
    async ping() {
      this.health = await api("health")
      if (!this.health.ok && this.semantic(this.method)) this.method = "dice"
    },
    go(i) {
      this.tab = i
      this.role = this.roles[Math.min(i, 2)]
      window.scrollTo(0, 0)
    },
    fresh() {
      this.org = this.s?.org || "教学中心"
      this.batch = "演示-" + token()
      this.request = token()
      this.go(0)
    },
    async load(id, tab) {
      const h = await api("history/" + id)
      this.history = h
      this.s = h.rounds[0]
      this.org = this.s.org
      this.batch = this.s.batch
      this.source = this.s.source
      this.selected = []
      this.comment = ""
      this.focus = 0
      this.request = token()
      this.info = await api("info")
      if(tab!==1||this.tab!==1)this.go(tab ?? this.next[0])
      this.start = Date.now()
    },
    openBatch(id) {
      this.run(() => this.load(id))
    },
    async send() {
      let form = new FormData()
      for (let k of ["org", "batch", "example", "source", "request", "method", "mode"])
        form.append(k, k === "mode" && !this.semantic(this.method) ? this.alias || "name" : this[k])
      if (this.file) form.append("upload", this.file)
      let result = await api("submit", form)
      this.file = null
      this.$refs.file.value = ""
      await this.load(result.id)
      if (result.notice) this.s.notice = result.notice
    },
    submit() {
      this.run(() => this.send())
    },
    edit(i, e) {
      let m = [...this.s.mapping]
      m[i] = e.target.value
      this.act("edit", m)
    },
    act(op, mapping = this.s.mapping) {
      this.run(async () => {
        const { id, seq, execution } = this.s
        await api("act", {
          op,
          id,
          seq,
          execution,
          mapping,
          method: this.method,
          mode: this.semantic(this.method) ? this.mode : this.alias || "name",
          comment: this.comment,
          selected: this.selected,
          elapsed: Date.now() - this.start,
        })
        await this.load(id, ["predict", "edit"].includes(op) ? 1 : op === "return" ? 2 : undefined)
      })
    },
    terminate() {
      if (confirm("终止后不能重交，确定吗？")) this.act("reject")
    },
    reset() {
      if (confirm("删除当前教学批次的所有轮次、关联模板与入库记录？"))
        this.run(async () => {
          await api("reset/" + this.s.id, {})
          this.alias = ""
          this.s = null
          this.fresh()
          this.info = await api("info")
        })
    },
    probe(k) {
      this.run(async () => {
        await this.ping()
        this.voltage = await api("voltage?method=" + k)
        this.$refs.dialog.showModal()
      })
    },
  },
  mounted() {
    this.run(async () => {
      this.info = await api("info")
      await this.ping()
      if (this.info.batches.length) await this.load(this.info.batches[0].id)
      else if (this.info.demo) await this.send()
    })
  },
}).mount("#app")
