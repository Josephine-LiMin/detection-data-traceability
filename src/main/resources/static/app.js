const token = () => crypto.randomUUID()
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
    methods: { exact: "精确字典", dice: "字符 Dice", bge: "BGE 语义", hybrid: "BGE + 按需分布重排" },
    info: {},
    s: null,
    history: {},
    health: {},
    voltage: {},
    org: "",
    batch: "",
    example: "",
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
    autoCount() {
      return this.s.prediction.columns.filter((x) => x.pick).length
    },
    pending() {
      return this.s.prediction.columns.filter((x, i) => this.needsReview(i)).length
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
    status(i) {
      const col = this.s.prediction.columns[i],
        value = this.s.mapping[i]
      if (value) {
        if (this.s.version) return "已确认"
        return value === col.pick ? "自动推荐" : "人工选择"
      }
      if (this.s.version || !col.top.length || col.pick) return "无对应"
      return col.note.includes("冲突") ? "目标冲突" : "待确认"
    },
    needsReview(i) {
      return ["待确认", "目标冲突"].includes(this.status(i))
    },
    basis(col) {
      const method = this.s.prediction.method
      if (method === "exact") return col.note || "名称或已选别名一致"
      if (method === "dice") return "字符交集 · Dice"
      return (
        { name: "列名", desc: "列名与说明", examples: "列名与示例", all: "列名、说明与示例" }[
          this.s.prediction.mode
        ] + " · 余弦"
      )
    },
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
      const wasOnline = this.health.ok
      this.health = await api("health")
      if (this.health.ok && !wasOnline) this.method = "bge"
      if (!this.health.ok && this.semantic(this.method)) this.method = "dice"
    },
    go(i) {
      this.tab = i
      this.role = this.roles[Math.min(i, 2)]
      window.scrollTo(0, 0)
    },
    fresh() {
      const now = new Date()
      const prefix =
        "JC-" +
        [now.getFullYear(), now.getMonth() + 1, now.getDate()]
          .map((n) => String(n).padStart(2, "0"))
          .join("") +
        "-"
      const n =
        (this.info.batches || []).reduce((max, b) => {
          const tail = b.serial_no.slice(prefix.length)
          return b.serial_no.startsWith(prefix) && /^[0-9]{1,9}$/.test(tail)
            ? Math.max(max, Number(tail))
            : max
        }, 0) + 1
      this.s = null
      this.org = ""
      this.batch = prefix + String(n).padStart(3, "0")
      this.source = this.alias = this.example = ""
      this.clearFile()
      this.error = ""
      this.amb = this.only = this.raw = false
      this.request = token()
      this.go(0)
    },
    clearFile() {
      this.file = null
      this.$refs.file.value = ""
    },
    async load(id, tab) {
      this.clearFile()
      this.example = ""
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
      if (tab !== 1 || this.tab !== 1) this.go(tab ?? this.next[0])
      this.start = Date.now()
    },
    openBatch(id) {
      this.run(() => this.load(id))
    },
    async send(sample = false) {
      if (!this.org.trim() || !this.batch.trim()) throw new Error("请输入提交方和业务批次号")
      if (sample ? !this.example : !this.file) throw new Error("请先选择文件")

      let form = new FormData()
      for (let k of ["org", "batch", "source", "request", "method", "mode"])
        form.append(k, k === "mode" && !this.semantic(this.method) ? this.alias || "name" : this[k])
      if (sample) form.append("example", this.example)
      else form.append("upload", this.file)
      let result = await api("submit", form)
      this.file = null
      this.$refs.file.value = ""
      await this.load(result.id)
      if (result.notice) this.s.notice = result.notice
    },
    submitExample() {
      this.$refs.system.close()
      this.run(() => this.send(true))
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
          this.$refs.system.close()
          this.alias = ""
          this.s = null
          this.info = await api("info")
          this.fresh()
        })
    },
    probe(k) {
      if (this.$refs.dialog.open) this.$refs.dialog.close()
      this.run(async () => {
        await this.ping()
        this.voltage = await api("voltage?method=" + k)
        if (!this.$refs.dialog.open) this.$refs.dialog.showModal()
      })
    },
  },
  mounted() {
    this.run(async () => {
      this.info = await api("info")
      await this.ping()
      this.fresh()
    })
  },
}).mount("#app")
