import SwiftUI

struct NanoMuseTodayRoom: View {
    var chrome: NanoMuseRoomChrome
    var onOpenGoals: () -> Void
    var onCreateReminder: () -> Void

    @Environment(\.scenePhase) private var scenePhase
    @State private var credentials = AppServerCredentialStore.load()
    @State private var snapshot: AppServerTodaySnapshot?
    @State private var isLoading = false
    @State private var errorMessage: String?
    @State private var notice: String?
    @State private var pendingCancel: AppServerTodayReminder?
    @State private var taskDraft = ""
    @State private var pendingEditTask: AppServerTodayTask?
    @State private var pendingDeleteTask: AppServerTodayTask?
    @State private var taskEditDraft = ""
    @State private var taskEditHasDueDate = false
    @State private var taskEditDueDate = Date()
    @State private var taskEditPriority = "normal"
    private let client = AppServerTodayClient()

    var body: some View {
        VStack(spacing: 0) {
            NanoMuseRoomHeader(chrome: chrome) {
                NanoMuseRoomMenu(chrome: chrome) {
                    NavigationLink {
                        AppServerPairingView {
                            credentials = AppServerCredentialStore.load()
                            if let credentials { Task { await refresh(credentials) } }
                        }
                    } label: {
                        Label(AppLocalized("App server connection"), systemImage: "server.rack")
                    }
                }
            }
            if let credentials {
                agenda(credentials: credentials)
            } else {
                NanoMuseEmptyState(
                    symbol: "calendar",
                    title: AppLocalized("Connect your Personal Agent server"),
                    message: AppLocalized("Today brings together your calendar, reminders and next steps. Pair this app with your Personal Agent server to see them here."),
                    hint: (AppLocalized("Connect server"), AppLocalized("Your server address and token are stored securely on this device."))
                )
                .overlay(alignment: .bottom) {
                    NavigationLink {
                        AppServerPairingView {
                            credentials = AppServerCredentialStore.load()
                            if let credentials { Task { await refresh(credentials) } }
                        }
                    } label: {
                        Label(AppLocalized("Connect server"), systemImage: "network")
                            .font(.body.weight(.semibold))
                            .padding(.horizontal, 18)
                            .padding(.vertical, 11)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(NanoMuseTones.action)
                    .padding(.bottom, 28)
                }
            }
        }
        .background(ChatColors.background.ignoresSafeArea())
        .sheet(item: $pendingEditTask) { item in
            NavigationStack {
                Form {
                    TextField(todayTaskLabel("What needs to get done?"), text: $taskEditDraft)
                    Toggle(todayTaskLabel("Set due date"), isOn: $taskEditHasDueDate)
                    if taskEditHasDueDate {
                        DatePicker(
                            todayTaskLabel("Due date and time"),
                            selection: $taskEditDueDate,
                            displayedComponents: [.date, .hourAndMinute]
                        )
                    }
                    Picker(todayTaskLabel("Priority"), selection: $taskEditPriority) {
                        Text(todayTaskLabel("Low")).tag("low")
                        Text(todayTaskLabel("Normal")).tag("normal")
                        Text(todayTaskLabel("High")).tag("high")
                    }
                }
                .navigationTitle(todayTaskLabel("Edit task"))
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(AppLocalized("Cancel")) { pendingEditTask = nil }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button(AppLocalized("Save")) {
                            let title = taskEditDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                            guard !title.isEmpty else { return }
                            guard let credentials else {
                                pendingEditTask = nil
                                return
                            }
                            pendingEditTask = nil
                            Task {
                                do {
                                    try await client.updateTaskDetails(id: item.id, title: title, dueAt: taskEditHasDueDate ? todayTaskDueAtISO8601(taskEditDueDate) : "", priority: taskEditPriority, credentials: credentials)
                                    await refresh(credentials)
                                } catch { errorMessage = todayError(error) }
                            }
                        }
                        .disabled(taskEditDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }
            }
        }
        .confirmationDialog(
            todayTaskLabel("Delete task?"),
            isPresented: Binding(
                get: { pendingDeleteTask != nil },
                set: { if !$0 { pendingDeleteTask = nil } }
            ),
            titleVisibility: .visible
        ) {
            Button(AppLocalized("Delete"), role: .destructive) {
                guard let item = pendingDeleteTask, let credentials else { return }
                pendingDeleteTask = nil
                Task {
                    do {
                        try await client.deleteTask(id: item.id, credentials: credentials)
                        await refresh(credentials)
                    } catch { errorMessage = todayError(error) }
                }
            }
            Button(AppLocalized("Cancel"), role: .cancel) { pendingDeleteTask = nil }
        } message: {
            Text(pendingDeleteTask?.title ?? "")
        }
        .onAppear {
            credentials = AppServerCredentialStore.load()
            if let credentials { Task { await refresh(credentials) } }
        }
        .onChange(of: scenePhase) { phase in
            guard phase == .active else { return }
            credentials = AppServerCredentialStore.load()
            if let credentials { Task { await refresh(credentials) } }
        }
        .alert(AppLocalized("Cancel this reminder?"), isPresented: Binding(
            get: { pendingCancel != nil },
            set: { if !$0 { pendingCancel = nil } }
        )) {
            Button(AppLocalized("Keep"), role: .cancel) { pendingCancel = nil }
            Button(AppLocalized("Cancel"), role: .destructive) {
                guard let item = pendingCancel, let credentials else { return }
                pendingCancel = nil
                Task {
                    do {
                        try await client.cancel(id: item.id, credentials: credentials)
                        notice = AppLocalized("Cancelled.")
                        await refresh(credentials)
                    } catch { errorMessage = todayError(error) }
                }
            }
        } message: {
            Text(pendingCancel?.text ?? "")
        }
    }

    private func agenda(credentials: AppServerCredentials) -> some View {
        List {
            Section {
                HStack {
                    Text(snapshot?.date ?? AppLocalized("Today"))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                    Spacer()
                    Button(action: onCreateReminder) {
                        Label(AppLocalized("Add reminder"), systemImage: "plus")
                    }
                    .font(.footnote)
                    Button {
                        Task { await refresh(credentials) }
                    } label: {
                        if isLoading { ProgressView() } else { Label(AppLocalized("Refresh"), systemImage: "arrow.clockwise") }
                    }
                    .disabled(isLoading)
                }
                if let errorMessage {
                    Label(errorMessage, systemImage: "exclamationmark.triangle")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                if let notice {
                    Label(notice, systemImage: "checkmark.circle")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }

            Section(AppLocalized("Calendar")) {
                ForEach(snapshot?.calendarErrors ?? [], id: \.self) { message in
                    Text(message).font(.footnote).foregroundStyle(.red)
                }
                if snapshot?.calendarConfigured == false {
                    Text(AppLocalized("No calendar is connected to this server."))
                        .font(.footnote).foregroundStyle(.secondary)
                } else if let events = snapshot?.events, events.isEmpty {
                    Text(AppLocalized("Nothing on your calendar today."))
                        .font(.footnote).foregroundStyle(.secondary)
                } else {
                    ForEach(snapshot?.events ?? []) { event in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(event.summary).font(.body.weight(.semibold))
                            Text(event.allDay ? AppLocalized("All day") : "\(clock(event.start)) – \(clock(event.end))")
                                .font(.caption).foregroundStyle(NanoMuseTones.action)
                            if !event.location.isEmpty {
                                Label(event.location, systemImage: "mappin")
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        }
                        .padding(.vertical, 3)
                    }
                }
            }

            Section(todayTaskLabel("Tasks")) {
                HStack {
                    TextField(AppLocalized("What needs to get done?"), text: $taskDraft)
                        .textFieldStyle(.roundedBorder)
                    Button {
                        let title = taskDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !title.isEmpty else { return }
                        Task {
                            do {
                                try await client.createTask(title: title, credentials: credentials)
                                taskDraft = ""
                                await refresh(credentials)
                            } catch { errorMessage = todayError(error) }
                        }
                    } label: {
                        Image(systemName: "plus.circle.fill")
                    }
                    .disabled(taskDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
                let tasks = snapshot?.tasks ?? []
                if tasks.isEmpty {
                    Text(todayTaskLabel("No tasks yet."))
                        .font(.footnote).foregroundStyle(.secondary)
                } else {
                    ForEach(tasks) { item in
                        HStack(spacing: 10) {
                            Button {
                                Task {
                                    do {
                                        try await client.setTaskStatus(
                                            id: item.id,
                                            status: item.status == "done" ? "open" : "done",
                                            credentials: credentials
                                        )
                                        await refresh(credentials)
                                    } catch { errorMessage = todayError(error) }
                                }
                            } label: {
                                Image(systemName: item.status == "done" ? "checkmark.circle.fill" : "circle")
                                    .foregroundStyle(item.status == "done" ? Color.accentColor : Color.secondary)
                            }
                            .buttonStyle(.plain)
                            VStack(alignment: .leading, spacing: 3) {
                                Text(item.title)
                                    .strikethrough(item.status == "done")
                                    .foregroundStyle(item.status == "done" ? .secondary : .primary)
                                if !item.description.isEmpty {
                                    Text(item.description).font(.caption).foregroundStyle(.secondary)
                                }
                                if let dueAt = item.dueAt, !dueAt.isEmpty {
                                    Text(todayTaskLabel("Due") + ": " + todayTaskDueLabel(dueAt)).font(.caption).foregroundStyle(.secondary)
                                }
                                Text(todayTaskLabel("Priority") + ": " + todayTaskLabel(item.priority)).font(.caption).foregroundStyle(.secondary)
                            }
                            Button {
                                taskEditDraft = item.title
                                taskEditHasDueDate = item.dueAt != nil && !(item.dueAt ?? "").isEmpty
                                taskEditDueDate = item.dueAt.flatMap(todayTaskDueDate) ?? Date()
                                taskEditPriority = item.priority
                                pendingEditTask = item
                            } label: {
                                Image(systemName: "pencil")
                            }
                            .buttonStyle(.borderless)
                            Button(role: .destructive) {
                                pendingDeleteTask = item
                            } label: {
                                Image(systemName: "trash")
                            }
                            .buttonStyle(.borderless)
                        }
                    }
                }
            }

            Section(AppLocalized("Reminders and routines")) {
                let active = (snapshot?.reminders ?? []).filter { $0.status == "active" }
                if active.isEmpty {
                    Text(AppLocalized("No active reminders or routines."))
                        .font(.footnote).foregroundStyle(.secondary)
                } else {
                    ForEach(active) { item in
                        VStack(alignment: .leading, spacing: 7) {
                            Text(item.text).font(.body.weight(.semibold))
                            Text([
                                item.nextAt.map { clock($0, timezone: item.timezone) },
                                item.repeatRule.isEmpty ? nil : item.repeatRule,
                                item.timezone,
                                item.kind == "task" ? AppLocalized("Agent routine") : AppLocalized("Reminder")
                            ].compactMap { $0 }.joined(separator: " · "))
                            .font(.caption).foregroundStyle(.secondary)
                            HStack {
                                Button {
                                    Task {
                                        do {
                                            try await client.fire(id: item.id, credentials: credentials)
                                            notice = AppLocalized("Sent to your agent.")
                                            await refresh(credentials)
                                        } catch { errorMessage = todayError(error) }
                                    }
                                } label: {
                                    Label(AppLocalized("Run now"), systemImage: "play.fill")
                                }
                                .font(.footnote)
                                Button(role: .destructive) { pendingCancel = item } label: {
                                    Text(AppLocalized("Cancel"))
                                }
                                .font(.footnote)
                            }
                        }
                        .padding(.vertical, 3)
                    }
                }
            }

            if let followups = snapshot?.followups, !followups.isEmpty {
                Section(AppLocalized("Needs your attention")) {
                    ForEach(followups) { item in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(item.title.isEmpty ? item.kind : item.title)
                                .font(.body.weight(.semibold))
                            if !item.detail.isEmpty {
                                Text(item.detail).font(.subheadline).foregroundStyle(.secondary)
                            }
                            Text([item.kind, item.due.flatMap { $0.isEmpty ? nil : clock($0) }].compactMap { $0 }.joined(separator: " · "))
                                .font(.caption).foregroundStyle(.secondary)
                        }
                        .padding(.vertical, 3)
                    }
                }
            }

            Section(AppLocalized("Next goal steps")) {
                if let goals = snapshot?.goals, goals.isEmpty {
                    Text(AppLocalized("No active goal steps waiting."))
                        .font(.footnote).foregroundStyle(.secondary)
                } else {
                    ForEach(snapshot?.goals ?? []) { goal in
                        Button(action: onOpenGoals) {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(goal.title).font(.body.weight(.semibold)).foregroundStyle(.primary)
                                if let next = goal.nextStep { Text(next).font(.subheadline).foregroundStyle(.secondary) }
                                Text([goal.due, "\(goal.progress.done)/\(goal.progress.total)"].compactMap { $0 }.joined(separator: " · "))
                                    .font(.caption)
                                    .foregroundStyle(goal.overdue ? .red : .secondary)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }

            if let checkIns = snapshot?.checkIns, !checkIns.isEmpty {
                Section(AppLocalized("Goal check-ins")) {
                    ForEach(checkIns) { checkIn in
                        Button(action: onOpenGoals) {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(checkIn.title).font(.body.weight(.semibold)).foregroundStyle(.primary)
                                Text(
                                    [
                                        clock(checkIn.at, timezone: checkIn.timezone),
                                        checkIn.cadence,
                                        checkIn.timezone,
                                    ]
                                        .compactMap { $0 }
                                        .joined(separator: " · ")
                                )
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .refreshable { await refresh(credentials) }
    }

    @MainActor
    private func refresh(_ credentials: AppServerCredentials) async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do { snapshot = try await client.load(credentials: credentials) }
        catch { errorMessage = todayError(error) }
    }

    private func clock(_ value: String, timezone: String? = nil) -> String {
        let zone = timezone.flatMap { TimeZone(identifier: $0) } ?? .current
        return todayClockLabel(value, timeZone: zone)
    }

    private func todayError(_ error: Error) -> String {
        if let error = error as? AppServerTodayClientError {
            switch error {
            case .unauthorized: return AppLocalized("The server rejected the saved token. Reconnect in server settings.")
            case .connection: return AppLocalized("Cannot reach your Personal Agent server. Check the network and server status.")
            case .server: return AppLocalized("The server could not complete the request.")
            case .invalidResponse: return AppLocalized("The server returned an unexpected response.")
            }
        }
        if let error = error as? AppServerConnectionError {
            switch error {
            case .invalidToken: return AppLocalized("The server rejected the saved token. Reconnect in server settings.")
            case .authenticationDisabled: return AppLocalized("Server authentication is disabled. Enable bearer-token authentication.")
            case .insecureRemoteURL: return AppLocalized("Remote servers must use HTTPS.")
            case .invalidURL: return AppLocalized("The saved server address is invalid.")
            default: return AppLocalized("Cannot reach your Personal Agent server. Check the network and server status.")
            }
        }
        return AppLocalized("Could not load Today.")
    }
}

private func todayTaskLabel(_ english: String) -> String {
    let language = AppBundle.current.preferredLocalizations.first ?? Locale.current.identifier
    if language.hasPrefix("zh") {
        switch english {
        case "Tasks": return "待办事项"
        case "What needs to get done?": return "接下来需要做什么？"
        case "No tasks yet.": return "还没有待办事项。"
        case "Edit task": return "编辑待办"
        case "Delete task?": return "确定删除这条待办吗？"
        case "Due date and time (ISO format, optional)": return "截止日期和时间（ISO 格式，可留空）"
        case "Priority": return "优先级"
        case "Low": return "低"
        case "Normal": return "普通"
        case "High": return "高"
        case "Due": return "截止"
        case "Set due date": return "设置截止时间"
        case "Due date and time": return "截止日期和时间"
        case "low": return "低"
        case "normal": return "普通"
        case "high": return "高"
        default: break
        }
    }
    return AppLocalized(english)
}

