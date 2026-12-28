import { createElement } from "react";
import { act, create, type ReactTestRenderer } from "react-test-renderer";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { api } from "../api";
import { setLocaleSetting } from "../i18n";
import type { CalendarData, StandaloneTask, UpcomingData } from "../types";
import { TodayScreen } from "./TodayScreen";

const store = vi.hoisted(() => ({ draft: vi.fn(), tasksVersion: 0 }));
vi.mock("../store", () => ({ useStore: () => store }));

let screen: ReactTestRenderer;

function renderedText(): string {
  const walk = (node: unknown): string => {
    if (typeof node === "string") return node;
    if (Array.isArray(node)) return node.map(walk).join(" ");
    if (node && typeof node === "object" && "children" in node) return walk((node as { children: unknown }).children);
    return "";
  };
  return walk(screen.toJSON());
}

const calendar = {
  enabled: true, configured: true, today: "2026-12-26", stale: false, fetched_at: null,
  feeds: [], events: [{
    uid: "event-1", summary: "Dentist", start: "2026-12-26T10:00:00+08:00",
    end: "2026-12-26T11:00:00+08:00", all_day: false, location: "Chaoyang",
    description: "", calendar: "Personal",
  }],
} as CalendarData;

const upcoming = {
  proactive: true, proactivity: "default", interval_minutes: 30, effective_interval_minutes: 30,
  quiet_hours: "", quiet_until: null, next_pass_at: null, busy: false, triggers: {} as never,
  reminders: [{
    id: "reminder-1", text: "Call mum", kind: "remind", thread: "main", status: "active",
    next_at: "2026-12-26T12:00:00+08:00", repeat: "", timezone: "Asia/Shanghai", created_at: "2026-12-25T10:00:00Z",
    last_fired_at: null, fired: 0,
  }],
  queue: [{
    goal_id: "goal-1", title: "Learn English", category: "learning", due: "2026-12-31",
    overdue: false, next_step: "Practice speaking", progress: { done: 1, total: 4 },
  }],
  check_ins: [{ goal_id: "goal-1", title: "Learn English", at: "2026-12-26T18:00:00+08:00", cadence: "daily", timezone: "Asia/Shanghai" }],
  waiting_followup: { kind: "waiting", id: "wait-1", subject: "Reply to Alex", quote: "Can you confirm?", sender: "Alex", due: "2026-12-26", time: "15:00", correction: "Need to reply" },
  followups: [{ kind: "goal", id: "followup-1", goal_id: "goal-1", title: "Learn English", due: "2026-12-26", days_until: 0, next_step: "Practice speaking" }],
} as UpcomingData;

const taskItems: StandaloneTask[] = [{
  id: "task-1", title: "Buy groceries", description: "", status: "open", priority: "normal",
  due_at: null, source: "user", created_at: "2026-12-25T10:00:00Z",
  updated_at: "2026-12-25T10:00:00Z", completed_at: null,
}];

beforeEach(() => {
  setLocaleSetting("en");
  store.draft.mockClear();
  store.tasksVersion = 0;
  vi.spyOn(api, "calendar").mockResolvedValue(calendar);
  vi.spyOn(api, "upcoming").mockResolvedValue(upcoming);
  vi.spyOn(api, "tasks").mockResolvedValue(taskItems);
});

afterEach(() => {
  if (screen) act(() => screen.unmount());
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe("TodayScreen", () => {
  it("aggregates calendar, reminders, follow-ups and goal actions", async () => {
    await act(async () => { screen = create(createElement(TodayScreen)); });
    const text = renderedText();
    expect(text).toContain("Dentist");
    expect(text).toContain("Call mum");
    expect(text).toContain("Asia/Shanghai");
    expect(text.match(/Asia\\/Shanghai/g)).toHaveLength(2);
    expect(text).toContain("Learn English");
    expect(text).toContain("Practice speaking");
    expect(text).toContain("Reply to Alex");
    expect(text).toContain("Buy groceries");
    expect(api.calendar).toHaveBeenCalledWith(1);
  });

  it("refreshes tasks when a live task-change event arrives", async () => {
    await act(async () => { screen = create(createElement(TodayScreen)); });
    expect(api.tasks).toHaveBeenCalledTimes(1);
    store.tasksVersion += 1;
    await act(async () => { screen.update(createElement(TodayScreen)); });
    expect(api.tasks).toHaveBeenCalledTimes(2);
  });

  it("creates a standalone task from Today", async () => {
    const input = { ...taskItems[0], id: "task-new", title: "Buy groceries" };
    vi.spyOn(api, "createTask").mockResolvedValue(input);
    await act(async () => { screen = create(createElement(TodayScreen)); });
    const field = screen.root.findAllByType("input").find((item) => item.props.placeholder === "What needs to get done?");
    await act(async () => { field?.props.onChange({ target: { value: "Buy groceries" } }); });
    const form = screen.root.findAllByType("form")[0];
    await act(async () => { form.props.onSubmit({ preventDefault() {} }); });
    expect(api.createTask).toHaveBeenCalledWith({ title: "Buy groceries" });
  });

  it("updates task due date and priority", async () => {
    const update = vi.spyOn(api, "updateTask").mockImplementation(async (id, patch) => ({
      ...taskItems[0], id, ...patch,
    } as StandaloneTask));
    await act(async () => { screen = create(createElement(TodayScreen)); });
    const due = screen.root.findAllByType("input").find((item) => item.props["aria-label"] === "Task due date and time");
    await act(async () => { due?.props.onChange({ target: { value: "2027-01-10T09:30" } }); });
    expect(update).toHaveBeenCalledWith("task-1", { due_at: new Date("2027-01-10T09:30").toISOString() });
    const priority = screen.root.findAllByType("select").find((item) => item.props["aria-label"] === "Task priority");
    await act(async () => { priority?.props.onChange({ target: { value: "high" } }); });
    expect(update).toHaveBeenCalledWith("task-1", { priority: "high" });
  });

  it("edits a standalone task inline through the shared task API", async () => {
    const updated = { ...taskItems[0], title: "Buy fruit" };
    const update = vi.spyOn(api, "updateTask").mockResolvedValue(updated);
    await act(async () => { screen = create(createElement(TodayScreen)); });
    const edit = screen.root.findAllByType("button").find((button) => button.props["aria-label"] === "Edit task");
    await act(async () => { edit?.props.onClick(); });
    const titleInput = screen.root.findAllByType("input").find((input) => input.props["aria-label"] === "Edit task");
    await act(async () => { titleInput?.props.onChange({ target: { value: "Buy fruit" } }); });
    const editForm = screen.root.findAllByType("form").find((form) =>
      form.findAllByType("input").some((input) => input.props["aria-label"] === "Edit task")
    );
    await act(async () => { editForm?.props.onSubmit({ preventDefault: () => undefined }); });
    expect(update).toHaveBeenCalledWith("task-1", { title: "Buy fruit" });
  });

  it("completes and reopens a standalone task through the task API", async () => {
    const done = { ...taskItems[0], status: "done" as const, completed_at: "2026-12-26T10:00:00Z" };
    const update = vi.spyOn(api, "updateTask").mockResolvedValue(done);
    await act(async () => { screen = create(createElement(TodayScreen)); });
    const complete = screen.root.findAllByType("button").find((button) => button.props["aria-label"] === "Complete task");
    await act(async () => { complete?.props.onClick(); });
    expect(update).toHaveBeenCalledWith("task-1", { status: "done" });
    const reopen = screen.root.findAllByType("button").find((button) => button.props["aria-label"] === "Reopen task");
    expect(reopen).toBeDefined();
  });

  it("prefills the chat when the user wants to add a reminder", async () => {
    await act(async () => { screen = create(createElement(TodayScreen)); });
    const add = screen.root.findAllByType("button").find((button) => renderedButtonText(button) === "Add reminder");
    expect(add).toBeDefined();
    await act(async () => { add?.props.onClick(); });
    expect(store.draft).toHaveBeenCalledWith("Help me set a reminder. Ask me for the details and time you need.");
  });

  it("fires a reminder through the existing API", async () => {
    vi.spyOn(api, "fireReminder").mockResolvedValue(upcoming.reminders[0]);
    await act(async () => { screen = create(createElement(TodayScreen)); });
    const run = screen.root.findAllByType("button").find((button) => renderedButtonText(button) === "Run now");
    expect(run).toBeDefined();
    await act(async () => { run?.props.onClick(); });
    expect(api.fireReminder).toHaveBeenCalledWith("reminder-1");
  });
});

function renderedButtonText(button: { props: { children?: unknown } }): string {
  const walk = (node: unknown): string => {
    if (typeof node === "string") return node;
    if (Array.isArray(node)) return node.map(walk).join(" ");
    if (node && typeof node === "object" && "props" in node) return walk((node as { props: { children?: unknown } }).props.children);
    return "";
  };
  return walk(button.props.children);
}
