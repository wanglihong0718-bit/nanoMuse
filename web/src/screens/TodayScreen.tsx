import { useCallback, useEffect, useState } from "react";
import { CalendarDays, CheckCircle2, Circle, Clock3, Loader2, Pencil, Plus, RefreshCw, Target, Trash2 } from "lucide-react";
import { api } from "../api";
import type { CalendarData, StandaloneTask, UpcomingData } from "../types";
import { useT } from "../i18n";
import { useStore } from "../store";

function displayTime(value: string | null | undefined, timezone = ""): string {
  if (!value) return "";
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? value
    : new Intl.DateTimeFormat(undefined, {
        hour: "numeric",
        minute: "2-digit",
        ...(timezone ? { timeZone: timezone } : {}),
      }).format(date);
}

function taskDateTime(value: string): Date {
  if (/^\d{4}-\d{2}-\d{2}$/.test(value)) return new Date(value + "T09:00:00");
  return new Date(value);
}

function taskDateTimeInput(value: string | null): string {
  if (!value) return "";
  const date = taskDateTime(value);
  if (Number.isNaN(date.getTime())) return "";
  const local = new Date(date.getTime() - date.getTimezoneOffset() * 60_000);
  return local.toISOString().slice(0, 16);
}

function taskDateTimeLabel(value: string | null): string {
  if (!value) return "";
  const date = taskDateTime(value);
  return Number.isNaN(date.getTime())
    ? value
    : new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short" }).format(date);
}

export function TodayScreen() {
  const t = useT();
  const { draft, tasksVersion } = useStore();
  const [calendar, setCalendar] = useState<CalendarData | null>(null);
  const [upcoming, setUpcoming] = useState<UpcomingData | null>(null);
  const [tasks, setTasks] = useState<StandaloneTask[]>([]);
  const [taskTitle, setTaskTitle] = useState("");
  const [editingTaskId, setEditingTaskId] = useState<string | null>(null);
  const [editingTaskTitle, setEditingTaskTitle] = useState("");
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const refresh = useCallback(async () => {
    setLoading(true);
    setError(null);
    const results = await Promise.allSettled([api.calendar(1), api.upcoming(), api.tasks(true)]);
    if (results[0].status === "fulfilled") setCalendar(results[0].value);
    if (results[1].status === "fulfilled") setUpcoming(results[1].value);
    if (results[2].status === "fulfilled") setTasks(results[2].value);
    if (results.some((result) => result.status === "rejected")) {
      setError(results.every((result) => result.status === "rejected") ? t("Could not load Today.") : t("Some Today information could not be loaded."));
    }
    setLoading(false);
  }, [t]);

  useEffect(() => { void refresh(); }, [refresh, tasksVersion]);

  const addTask = async () => {
    const title = taskTitle.trim();
    if (!title) return;
    setBusyId("new-task");
    setError(null);
    try {
      const created = await api.createTask({ title });
      setTasks((current) => [created, ...current]);
      setTaskTitle("");
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : t("The action failed."));
    } finally { setBusyId(null); }
  };

  const toggleTask = async (task: StandaloneTask) => {
    setBusyId(task.id);
    setError(null);
    try {
      const updated = await api.updateTask(task.id, { status: task.status === "done" ? "open" : "done" });
      setTasks((current) => current.map((item) => item.id === task.id ? updated : item));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : t("The action failed."));
    } finally { setBusyId(null); }
  };

  const patchTask = async (task: StandaloneTask, patch: Partial<Pick<StandaloneTask, "due_at" | "priority">>) => {
    setBusyId(task.id);
    setError(null);
    try {
      const updated = await api.updateTask(task.id, patch);
      setTasks((current) => current.map((item) => item.id === task.id ? updated : item));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : t("The action failed."));
    } finally { setBusyId(null); }
  };

  const editTask = (task: StandaloneTask) => {
    setEditingTaskId(task.id);
    setEditingTaskTitle(task.title);
  };

  const saveTaskTitle = async (task: StandaloneTask) => {
    const title = editingTaskTitle.trim();
    if (!title) return;
    setBusyId(task.id);
    setError(null);
    try {
      const updated = await api.updateTask(task.id, { title });
      setTasks((current) => current.map((item) => item.id === task.id ? updated : item));
      setEditingTaskId(null);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : t("The action failed."));
    } finally { setBusyId(null); }
  };

  const removeTask = async (task: StandaloneTask) => {
    if (!window.confirm(t("Delete task?") + "\n\n" + task.title)) return;
    setBusyId(task.id);
    setError(null);
    try {
      await api.deleteTask(task.id);
      setTasks((current) => current.filter((item) => item.id !== task.id));
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : t("The action failed."));
    } finally { setBusyId(null); }
  };

  const runReminder = async (id: string) => {
    setBusyId(id);
    setNotice(null);
    try {
      await api.fireReminder(id);
      setNotice(t("Sent to your agent."));
      await refresh();
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : t("The action failed."));
    } finally { setBusyId(null); }
  };

  const cancelReminder = async (id: string, text: string) => {
    if (!window.confirm(t("Cancel this reminder?") + "\n\n" + text)) return;
    setBusyId(id);
    setNotice(null);
    try {
      await api.cancelReminder(id);
      setNotice(t("Cancelled."));
      await refresh();
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : t("The action failed."));
    } finally { setBusyId(null); }
  };

  const reminders = (upcoming?.reminders ?? []).filter((item) => item.status === "active");
  const events = calendar?.events ?? [];
  const followups = upcoming?.followups ?? [];
  const waitingFollowup = upcoming?.waiting_followup;
  const goals = upcoming?.queue ?? [];
  const checkIns = upcoming?.check_ins ?? [];

  return (
    <div className="mx-auto flex h-full min-h-0 w-full max-w-[760px] flex-col">
      <header className="flex shrink-0 items-center justify-between gap-3 px-5 py-4">
        <div>
          <h1 className="text-lg font-semibold">{t("Today")}</h1>
          <p className="text-xs text-muted">{calendar?.today ?? new Date().toLocaleDateString()}</p>
        </div>
        <div className="flex items-center gap-2">
          <button type="button" onClick={() => draft(t("Help me set a reminder. Ask me for the details and time you need."))} className="flex items-center gap-1.5 rounded-full bg-ink px-3 py-2 text-xs font-medium text-ink-fg">
            <Plus size={15} />{t("Add reminder")}
          </button>
          <button type="button" onClick={() => void refresh()} disabled={loading} aria-label={t("Refresh Today")} className="rounded-full p-2 text-muted hover:bg-surface-2 disabled:opacity-50">
            {loading ? <Loader2 className="animate-spin" size={18} /> : <RefreshCw size={18} />}
          </button>
        </div>
      </header>
      {error && <p role="alert" className="mx-5 mb-3 rounded-xl bg-surface-2 px-3 py-2 text-sm text-danger">{error}</p>}
      {notice && <p role="status" className="mx-5 mb-3 text-sm text-muted">{notice}</p>}
      <div className="min-h-0 flex-1 overflow-y-auto px-4 pb-24">
        <section className="mb-5">
          <h2 className="mb-2 flex items-center gap-2 px-1 text-sm font-semibold"><CheckCircle2 size={16} />{t("Tasks")}</h2>
          <form className="mb-2 flex gap-2" onSubmit={(event) => { event.preventDefault(); void addTask(); }}>
            <input aria-label={t("Add a task")} value={taskTitle} onChange={(event) => setTaskTitle(event.target.value)} placeholder={t("What needs to get done?")} className="min-w-0 flex-1 rounded-xl border border-border bg-surface px-3 py-2 text-sm outline-none focus:border-ink" />
            <button type="submit" disabled={!taskTitle.trim() || busyId === "new-task"} className="rounded-xl bg-ink px-3 py-2 text-sm font-medium text-ink-fg disabled:opacity-50"><Plus size={16} /></button>
          </form>
          {tasks.length === 0 ? <p className="rounded-xl bg-surface-2 p-4 text-sm text-muted">{t("No tasks yet.")}</p> :
            <div className="divide-y divide-border rounded-xl border border-border bg-surface">
              {tasks.map((task) => <article key={task.id} className="flex items-center gap-3 px-3 py-3">
                <button type="button" aria-label={task.status === "done" ? t("Reopen task") : t("Complete task")} disabled={busyId === task.id} onClick={() => void toggleTask(task)} className="shrink-0 text-muted disabled:opacity-50">
                  {task.status === "done" ? <CheckCircle2 size={19} /> : <Circle size={19} />}
                </button>
                <div className="min-w-0 flex-1">
                  {editingTaskId === task.id ? (
                    <form className="flex flex-wrap gap-2" onSubmit={(event) => { event.preventDefault(); void saveTaskTitle(task); }}>
                      <input
                        aria-label={t("Edit task")}
                        value={editingTaskTitle}
                        onChange={(event) => setEditingTaskTitle(event.target.value)}
                        disabled={busyId === task.id}
                        className="min-w-0 flex-1 rounded-lg border border-border bg-surface px-2 py-1 text-sm"
                      />
                      <button type="submit" disabled={!editingTaskTitle.trim() || busyId === task.id} className="rounded-lg bg-ink px-2 py-1 text-xs text-ink-fg disabled:opacity-50">{t("Save")}</button>
                      <button type="button" onClick={() => setEditingTaskId(null)} disabled={busyId === task.id} className="rounded-lg border border-border px-2 py-1 text-xs">{t("Cancel")}</button>
                    </form>
                  ) : (
                    <p className={task.status === "done" ? "text-sm text-muted line-through" : "text-sm font-medium"}>{task.title}</p>
                  )}
                  {task.description && <p className="mt-0.5 text-xs text-muted">{task.description}</p>}
                  {task.due_at && <p className="mt-1 text-xs text-muted">{t("Due")}: {taskDateTimeLabel(task.due_at)}</p>}
                  <div className="mt-2 flex flex-wrap items-center gap-2">
                    <label className="flex items-center gap-1 text-xs text-muted">
                      {t("Due date and time")}
                      <input
                        aria-label={t("Task due date and time")}
                        type="datetime-local"
                        value={taskDateTimeInput(task.due_at)}
                        disabled={busyId === task.id}
                        onChange={(event) => void patchTask(task, { due_at: event.target.value ? new Date(event.target.value).toISOString() : "" })}
                        className="max-w-[190px] rounded-lg border border-border bg-surface px-2 py-1 text-xs text-ink"
                      />
                    </label>
                    <label className="flex items-center gap-1 text-xs text-muted">
                      {t("Priority")}
                      <select
                        aria-label={t("Task priority")}
                        value={task.priority}
                        disabled={busyId === task.id}
                        onChange={(event) => void patchTask(task, { priority: event.target.value as StandaloneTask["priority"] })}
                        className="rounded-lg border border-border bg-surface px-2 py-1 text-xs text-ink"
                      >
                        <option value="low">{t("Low")}</option>
                        <option value="normal">{t("Normal")}</option>
                        <option value="high">{t("High")}</option>
                      </select>
                    </label>
                  </div>
                </div>
                <button type="button" aria-label={t("Edit task")} disabled={busyId === task.id || editingTaskId === task.id} onClick={() => editTask(task)} className="shrink-0 rounded-lg p-2 text-muted hover:bg-surface-2 disabled:opacity-50"><Pencil size={15} /></button>
                <button type="button" aria-label={t("Delete task")} disabled={busyId === task.id} onClick={() => void removeTask(task)} className="shrink-0 rounded-lg p-2 text-muted hover:bg-surface-2 disabled:opacity-50"><Trash2 size={15} /></button>
              </article>)}
            </div>}
        </section>

        <section className="mb-5">
          <h2 className="mb-2 flex items-center gap-2 px-1 text-sm font-semibold"><CalendarDays size={16} />{t("Calendar")}</h2>
          {calendar?.feeds.filter((feed) => feed.error).map((feed) => <p key={feed.name} role="status" className="mb-2 rounded-xl bg-surface-2 p-3 text-xs text-danger">{feed.name}: {feed.error}</p>)}
          {!calendar ? <p className="rounded-xl bg-surface-2 p-4 text-sm text-muted">{loading ? t("Loading calendar…") : t("Calendar information could not be loaded.")}</p> : !calendar.configured ? <p className="rounded-xl bg-surface-2 p-4 text-sm text-muted">{t("No calendar is connected to this server.")}</p> :
            events.length === 0 ? <p className="rounded-xl bg-surface-2 p-4 text-sm text-muted">{t("Nothing on your calendar today.")}</p> :
            <div className="divide-y divide-border rounded-xl border border-border bg-surface">
              {events.map((event) => <article key={event.uid + event.start} className="px-4 py-3">
                <p className="font-medium">{event.summary}</p>
                <p className="mt-1 text-xs text-muted">{event.all_day ? t("All day") : displayTime(event.start) + " – " + displayTime(event.end)}{event.location ? " · " + event.location : ""}</p>
              </article>)}
            </div>}
        </section>

        <section className="mb-5">
          <h2 className="mb-2 flex items-center gap-2 px-1 text-sm font-semibold"><Clock3 size={16} />{t("Reminders and routines")}</h2>
          {reminders.length === 0 ? <p className="rounded-xl bg-surface-2 p-4 text-sm text-muted">{t("No active reminders or routines.")}</p> :
            <div className="space-y-2">
              {reminders.map((item) => <article key={item.id} className="rounded-xl border border-border bg-surface p-4">
                <p className="font-medium">{item.text}</p>
                <p className="mt-1 text-xs text-muted">{[displayTime(item.next_at, item.timezone ?? ""), item.repeat, item.timezone, item.kind === "task" ? t("Agent routine") : t("Reminder")].filter(Boolean).join(" · ")}</p>
                <div className="mt-3 flex gap-2">
                  <button type="button" disabled={busyId === item.id} onClick={() => void runReminder(item.id)} className="rounded-full bg-ink px-3 py-1.5 text-xs font-medium text-ink-fg disabled:opacity-50">{t("Run now")}</button>
                  <button type="button" disabled={busyId === item.id} onClick={() => void cancelReminder(item.id, item.text)} className="rounded-full px-3 py-1.5 text-xs text-muted hover:bg-surface-2 disabled:opacity-50">{t("Cancel")}</button>
                </div>
              </article>)}
            </div>}
        </section>

        {(followups.length > 0 || waitingFollowup) && <section className="mb-5">
          <h2 className="mb-2 flex items-center gap-2 px-1 text-sm font-semibold"><Target size={16} />{t("Needs your attention")}</h2>
          <div className="divide-y divide-border rounded-xl border border-border bg-surface">
            {waitingFollowup && <article key={waitingFollowup.id} className="px-4 py-3">
              <p className="font-medium">{waitingFollowup.subject}</p>
              <p className="mt-1 text-sm text-muted">{waitingFollowup.quote}</p>
              <p className="mt-1 text-sm text-muted">{waitingFollowup.correction}</p>
              <p className="mt-1 text-xs text-muted">{[waitingFollowup.sender, waitingFollowup.due, waitingFollowup.time].filter(Boolean).join(" · ")}</p>
            </article>}
            {followups.map((item) => <article key={item.id} className="px-4 py-3">
              <p className="font-medium">{"title" in item ? item.title : item.titles.join(" · ")}</p>
              {"next_step" in item && item.next_step && <p className="mt-1 text-sm text-muted">{item.next_step}</p>}
              {"detail" in item && item.detail && <p className="mt-1 text-sm text-muted">{item.detail}</p>}
              {"titles" in item && <p className="mt-1 text-sm text-muted">{item.titles.join(" · ")}</p>}
              <p className="mt-1 text-xs text-muted">{item.kind}</p>
            </article>)}
          </div>
        </section>}

        <section className="mb-5">
          <h2 className="mb-2 flex items-center gap-2 px-1 text-sm font-semibold"><Target size={16} />{t("Next goal steps")}</h2>
          {goals.length === 0 ? <p className="rounded-xl bg-surface-2 p-4 text-sm text-muted">{t("No active goal steps waiting.")}</p> :
            <div className="divide-y divide-border rounded-xl border border-border bg-surface">
              {goals.map((goal) => <article key={goal.goal_id} className="px-4 py-3">
                <p className="font-medium">{goal.title}</p>
                {goal.next_step && <p className="mt-1 text-sm text-muted">{goal.next_step}</p>}
                <p className={["mt-1 text-xs", goal.overdue ? "text-danger" : "text-muted"].join(" ")}>{[goal.due, goal.progress.done + "/" + goal.progress.total].filter(Boolean).join(" · ")}</p>
              </article>)}
            </div>}
        </section>

        {checkIns.length > 0 && <section className="mb-5">
          <h2 className="mb-2 px-1 text-sm font-semibold">{t("Goal check-ins")}</h2>
          <div className="divide-y divide-border rounded-xl border border-border bg-surface">
            {checkIns.map((item) => <article key={item.goal_id + item.at} className="px-4 py-3">
              <p className="font-medium">{item.title}</p>
              <p className="mt-1 text-xs text-muted">
                {displayTime(item.at, item.timezone ?? "")} · {item.cadence}
                {item.timezone ? ` · ${item.timezone}` : ""}
              </p>
            </article>)}
          </div>
        </section>}
        {loading && !upcoming && <div className="flex justify-center py-8 text-muted"><Loader2 className="animate-spin" size={18} /></div>}
      </div>
    </div>
  );
}
