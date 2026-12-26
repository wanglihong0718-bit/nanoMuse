//
//  MemoryManagementView.swift
//  MinisApp
//
//  Settings-level memory management: unified file list with edit/delete.
//

import SwiftUI

private struct LocalMemoryFilesView: View {
    @State private var memoryFiles: [MemoryFileItem] = []
    @State private var forceSyncToast: String?
    @AppStorage("cloudSync.v2.enabled") private var iCloudSyncEnabled: Bool = false
    /// [T-memory-global-toggle-settings-ui-ios] Global default for whether
    /// a NEW session starts with memory enabled. Default true preserves
    /// today's behavior. Already-created sessions keep their own per-
    /// session memoryEnabled value (toggled via the /memory slash command)
    /// and are not affected when this global is changed.
    @AppStorage("memory.global.enabled") private var memoryGlobalEnabled: Bool = true

    var body: some View {
        List {
            Section {
                Toggle(AppLocalized("settings_memory_global_enabled"), isOn: $memoryGlobalEnabled)
            } footer: {
                Text(AppLocalized("settings_memory_global_enabled_footer"))
            }

            ForEach(memoryFiles) { file in
                NavigationLink {
                    MemoryFileEditView(fileName: file.name, isGlobal: file.isGlobal)
                } label: {
                    VStack(alignment: .leading, spacing: 3) {
                        HStack {
                            Text(file.name)
                                .font(.body)
                            if !file.fileSize.isEmpty {
                                Text(file.fileSize)
                                    .font(.caption2)
                                    .foregroundStyle(.tertiary)
                            }
                            Spacer()
                            Text(file.modifiedDate)
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                        if !file.preview.isEmpty {
                            Text(file.preview)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                        }
                    }
                }
            }
            .onDelete { offsets in
                deleteFiles(at: offsets)
            }
        }
        .navigationTitle("Memory")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            // nanoMuse: the iOS 27 SDK's ToolbarContentBuilder has no `buildLimitedAvailability` below
            // iOS 17.5, so `if #available` cannot stand at the toolbar's level on a 16.0 target (Xcode
            // 27.0 refuses the file). The check moved inside the item, a ViewBuilder, where it may stand;
            // `.navigationBarTrailing` is `.topBarTrailing`'s older name and needs none.
            if iCloudSyncEnabled { // nanoMuse: was `if #available(iOS 17.0, *), iCloudSyncEnabled {`
                ToolbarItem(placement: .navigationBarTrailing) { // nanoMuse: was `.topBarTrailing` (iOS 17+)
                    if #available(iOS 17.0, *) { // nanoMuse: `forceSyncMemory()` is iOS 17+
                    Menu {
                        Button {
                            Task { await forceSyncMemory() }
                        } label: {
                            Label(AppLocalized("Force iCloud Sync"),
                                  systemImage: "arrow.triangle.2.circlepath.icloud")
                        }
                    } label: {
                        Image(systemName: "ellipsis.circle")
                    }
                    } // nanoMuse:
                }
            }
        }
        .overlay(alignment: .top) {
            if let msg = forceSyncToast {
                Text(msg)
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(Color.accentColor, in: Capsule())
                    .padding(.top, 8)
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .animation(.spring(response: 0.3), value: forceSyncToast)
        .onAppear { loadFiles() }
        // Refresh when an inbound iCloud merge / memory_write tool / another
        // view writes a memory file. Cheap operation (directory list +
        // per-file mtime/size attrs), safe to run on every notification.
        .onReceive(NotificationCenter.default.publisher(for: .memoryFilesDidChange)) { _ in
            loadFiles()
        }
    }

    @available(iOS 17.0, *)
    private func forceSyncMemory() async {
        let count = await ForceSyncHelper.markMemoryDirty()
        await ForceSyncHelper.bidirectionalSync(
            recordTypes: ["MemoryGlobalV2", "MemoryDailyV2"])
        forceSyncToast = AppLocalized("Synced \(count) memory files")
        DispatchQueue.main.asyncAfter(deadline: .now() + 3) {
            forceSyncToast = nil
        }
    }

    private func loadFiles() {
        let fm = FileManager.default
        let memDir = AIChatViewModel.minisMemoryPersistentDir
        try? fm.createDirectory(at: memDir, withIntermediateDirectories: true)

        // GLOBAL.md always first
        let globalURL = memDir.appendingPathComponent("GLOBAL.md")
        var items: [MemoryFileItem] = []

        let globalModDate = (try? fm.attributesOfItem(atPath: globalURL.path)[.modificationDate] as? Date) ?? Date()
        let globalContent = (try? String(contentsOf: globalURL, encoding: .utf8)) ?? ""
        let globalPreview = firstMemoryLine(from: globalContent)
        let globalSize = (try? fm.attributesOfItem(atPath: globalURL.path)[.size] as? Int) ?? 0
        items.append(MemoryFileItem(name: "GLOBAL.md", isGlobal: true, modifiedDate: formatDate(globalModDate), fileSize: formatFileSize(globalSize), preview: globalPreview))

        // Daily logs sorted by name descending
        if let files = try? fm.contentsOfDirectory(at: memDir, includingPropertiesForKeys: [.contentModificationDateKey], options: [.skipsHiddenFiles]) {
            let dailyFiles = files
                .filter { $0.pathExtension == "md" && $0.lastPathComponent != "GLOBAL.md" }
                .sorted { $0.lastPathComponent > $1.lastPathComponent }

            for url in dailyFiles {
                let name = url.lastPathComponent
                let modDate = (try? fm.attributesOfItem(atPath: url.path)[.modificationDate] as? Date) ?? Date()
                let size = (try? fm.attributesOfItem(atPath: url.path)[.size] as? Int) ?? 0
                let content = (try? String(contentsOf: url, encoding: .utf8)) ?? ""
                let preview = firstMemoryLine(from: content)
                items.append(MemoryFileItem(name: name, isGlobal: false, modifiedDate: formatDate(modDate), fileSize: formatFileSize(size), preview: preview))
            }
        }

        memoryFiles = items
    }

    private func deleteFiles(at offsets: IndexSet) {
        let fm = FileManager.default
        let memDir = AIChatViewModel.minisMemoryPersistentDir
        for idx in offsets {
            let file = memoryFiles[idx]
            if file.isGlobal { continue }
            let url = memDir.appendingPathComponent(file.name)
            try? fm.removeItem(at: url)
        }
        let deletable = IndexSet(offsets.filter { !memoryFiles[$0].isGlobal })
        memoryFiles.remove(atOffsets: deletable)
    }

    private func firstMemoryLine(from content: String) -> String {
        let line = content
            .components(separatedBy: "\n")
            .first { !$0.hasPrefix("<!--") && !$0.trimmingCharacters(in: .whitespaces).isEmpty }
        return String((line ?? "").prefix(100))
    }

    private func formatFileSize(_ bytes: Int) -> String {
        if bytes < 1024 { return "\(bytes) B" }
        let kb = Double(bytes) / 1024.0
        if kb < 1024 { return String(format: "%.1f KB", kb) }
        let mb = kb / 1024.0
        return String(format: "%.1f MB", mb)
    }

    private func formatDate(_ date: Date) -> String {
        let fmt = DateFormatter()
        fmt.dateFormat = "yyyy-MM-dd HH:mm"
        return fmt.string(from: date)
    }
}

// MARK: - Personal Agent structured memory

/// Uses the Python app server's structured-memory contract when paired.
/// The existing Markdown file manager remains available as a separate screen.
struct MemoryManagementView: View {
    @State private var credentials = AppServerCredentialStore.load()
    @State private var memories: [AppServerMemoryItem] = []
    @State private var history: [AppServerMemoryChange] = []
    @State private var showingHistory = false
    @State private var isLoading = false
    @State private var errorMessage: String?
    @State private var pendingForget: AppServerMemoryItem?
    @State private var showForgetConfirmation = false
    @State private var showEditor = false
    @State private var editingMemory: AppServerMemoryItem?
    @State private var editorContent = ""
    @State private var editorCategory = "profile"
    @State private var tidyPreview: AppServerMemoryTidyReport?
    @State private var showTidyConfirmation = false

    private let client = AppServerMemoryClient()

    private struct MemoryCategoryGroup: Identifiable {
        let key: String
        let values: [AppServerMemoryItem]
        var id: String { key }
    }

    private var groupedMemories: [MemoryCategoryGroup] {
        let groups = Dictionary(grouping: memories, by: { $0.category.isEmpty ? "general" : $0.category })
        return groups.keys.sorted().map { key in
            MemoryCategoryGroup(
                key: key,
                values: (groups[key] ?? []).sorted { $0.createdAt > $1.createdAt }
            )
        }
    }

    var body: some View {
        Group {
            if let credentials {
                structuredMemoryList(credentials: credentials)
            } else {
                pairingRequiredList
            }
        }
        .navigationTitle("Memory")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            credentials = AppServerCredentialStore.load()
            if let credentials { load(credentials) }
        }
        .alert("Forget this memory?", isPresented: $showForgetConfirmation) {
            Button("Cancel", role: .cancel) { pendingForget = nil }
            Button("Forget", role: .destructive) {
                if let item = pendingForget, let credentials {
                    forget(item, credentials: credentials)
                }
                pendingForget = nil
            }
        } message: {
            Text(pendingForget?.content ?? "This memory will be removed from the structured memory store.")
        }
    }

    private var pairingRequiredList: some View {
        List {
            Section {
                Text("Connect Personal Agent to your Python app server to view and manage structured memories.")
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                NavigationLink {
                    AppServerPairingView {
                        credentials = AppServerCredentialStore.load()
                        if let credentials { load(credentials) }
                    }
                } label: {
                    Label("Connect app server", systemImage: "network")
                }
            }
            Section("Local Markdown files") {
                NavigationLink {
                    LocalMemoryFilesView()
                } label: {
                    Label("Manage local memory files", systemImage: "doc.text")
                }
                Text("These files are separate from structured memories stored on the app server.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
    }

    private func structuredMemoryList(credentials: AppServerCredentials) -> some View {
        List {
            Section {
                Picker("View", selection: $showingHistory) {
                    Text("Memories").tag(false)
                    Text("Change history").tag(true)
                }
                .pickerStyle(.segmented)
                NavigationLink {
                    AppServerPairingView {
                        self.credentials = AppServerCredentialStore.load()
                        if let updated = self.credentials { load(updated) }
                        else { memories = []; history = [] }
                    }
                } label: {
                    Label("App server connection", systemImage: "server.rack")
                }
            }

            if let errorMessage {
                Section {
                    Label(errorMessage, systemImage: "exclamationmark.triangle")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }

            if showingHistory {
                if history.isEmpty && !isLoading {
                    VStack(spacing: 8) { Label("No changes yet", systemImage: "clock.arrow.circlepath"); Text("Memory changes will appear here.").font(.footnote).foregroundStyle(.secondary) }.frame(maxWidth: .infinity).padding(.vertical, 24)
                } else {
                    Section("Recent changes") {
                        ForEach(history) { change in
                            VStack(alignment: .leading, spacing: 6) {
                                HStack {
                                    Text(change.action.capitalized)
                                        .font(.body.weight(.medium))
                                    Spacer()
                                    Text(change.at)
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                                if !change.reason.isEmpty {
                                    Text(change.reason)
                                        .font(.subheadline)
                                        .foregroundStyle(.secondary)
                                }
                                if !change.restored {
                                    Button {
                                        restore(change, credentials: credentials)
                                    } label: {
                                        Label("Undo", systemImage: "arrow.uturn.backward")
                                    }
                                    .font(.footnote.weight(.medium))
                                } else {
                                    Text("Restored")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                            }
                            .padding(.vertical, 4)
                        }
                    }
                }
            } else {
                if memories.isEmpty && !isLoading {
                    VStack(spacing: 8) { Label("No structured memories", systemImage: "brain"); Text("Memories saved on the app server will appear here.").font(.footnote).foregroundStyle(.secondary) }.frame(maxWidth: .infinity).padding(.vertical, 24)
                } else {
                    ForEach(groupedMemories) { group in
                        Section(categoryTitle(group.key)) {
                            ForEach(group.values) { item in
                                VStack(alignment: .leading, spacing: 7) {
                                    HStack(alignment: .top) {
                                        Text(item.content)
                                            .font(.body)
                                            .textSelection(.enabled)
                                        Spacer(minLength: 8)
                                        Button {
                                            editingMemory = item
                                            editorContent = item.content
                                            editorCategory = item.category
                                            showEditor = true
                                        } label: {
                                            Image(systemName: "pencil")
                                        }
                                        .buttonStyle(.borderless)
                                        .accessibilityLabel("Edit memory")
                                    }
                                    HStack(spacing: 8) {
                                        if !item.source.isEmpty {
                                            Label(item.source, systemImage: "tray")
                                        }
                                        if !item.createdAt.isEmpty {
                                            Text(item.createdAt)
                                        }
                                        if !item.updatedAt.isEmpty {
                                            Text("Updated \(item.updatedAt)")
                                        }
                                    }
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                                }
                                .padding(.vertical, 4)
                                .swipeActions(edge: .trailing) {
                                    Button(role: .destructive) {
                                        pendingForget = item
                                        showForgetConfirmation = true
                                    } label: {
                                        Label("Forget", systemImage: "trash")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Section("Local Markdown files") {
                NavigationLink {
                    LocalMemoryFilesView()
                } label: {
                    Label("Manage local memory files", systemImage: "doc.text")
                }
            }
        }
        .overlay {
            if isLoading { ProgressView() }
        }
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                Button {
                    editingMemory = nil
                    editorContent = ""
                    editorCategory = "profile"
                    showEditor = true
                } label: {
                    Image(systemName: "plus")
                }
                .accessibilityLabel("Add memory")
                if memories.count >= 2 {
                    Button {
                        Task {
                            do {
                                let report = try await client.previewTidy(credentials: credentials)
                                if !report.planned.isEmpty {
                                    tidyPreview = report
                                    showTidyConfirmation = true
                                } else {
                                    errorMessage = "Nothing needs tidying."
                                }
                            } catch {
                                errorMessage = memoryErrorText(error)
                            }
                        }
                    } label: {
                        Image(systemName: "sparkles")
                    }
                    .accessibilityLabel("Preview memory tidy-up")
                }
                Button {
                    load(credentials)
                } label: {
                    Image(systemName: "arrow.clockwise")
                }
                .disabled(isLoading)
                .accessibilityLabel("Refresh memory")
            }
        }
        .sheet(isPresented: $showEditor) {
            NavigationStack {
                Form {
                    Section("Memory") {
                        TextEditor(text: $editorContent)
                            .frame(minHeight: 110)
                        TextField("Category", text: $editorCategory)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                    }
                }
                .navigationTitle(editingMemory == nil ? "Add memory" : "Edit memory")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Cancel") { showEditor = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Save") {
                            saveMemory(credentials: credentials)
                        }
                        .disabled(editorContent.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ||
                                  editorCategory.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ||
                                  isLoading)
                    }
                }
            }
        }
        .alert("Apply memory tidy-up?", isPresented: $showTidyConfirmation) {
            Button("Cancel", role: .cancel) { tidyPreview = nil }
            Button("Apply") { applyTidy(credentials: credentials) }
        } message: {
            let report = tidyPreview
            Text(report.map {
                "This pass will merge \($0.plannedMergeCount) groups and remove \($0.plannedDropCount) items. You can undo each change in history.\n\n" +
                $0.planned.prefix(4).map { $0.reason ?? $0.op }.joined(separator: "\n")
            } ?? "Review the proposed changes before applying.")
        }
        .refreshable { await refresh(credentials) }
    }

    private func categoryTitle(_ key: String) -> String {
        switch key {
        case "profile": return "Profile"
        case "preference": return "Preferences"
        case "people": return "People"
        case "routine": return "Routines"
        case "constraint": return "Constraints"
        case "general": return "General"
        case "approval_feedback": return "Approval feedback"
        default: return key.replacingOccurrences(of: "_", with: " ").capitalized
        }
    }

    private func load(_ credentials: AppServerCredentials) {
        Task { await refresh(credentials) }
    }

    @MainActor
    private func refresh(_ credentials: AppServerCredentials) async {
        guard !isLoading else { return }
        isLoading = true
        defer { isLoading = false }
        do {
            async let items = client.list(credentials: credentials)
            async let changes = client.changes(credentials: credentials, limit: 30)
            memories = try await items
            history = try await changes
            errorMessage = nil
        } catch {
            errorMessage = memoryErrorText(error)
        }
    }

    private func saveMemory(credentials: AppServerCredentials) {
        let content = editorContent.trimmingCharacters(in: .whitespacesAndNewlines)
        let category = editorCategory.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !content.isEmpty, !category.isEmpty else { return }
        Task {
            isLoading = true
            do {
                if let editingMemory {
                    _ = try await client.update(id: editingMemory.id, content: content, category: category, credentials: credentials)
                } else {
                    _ = try await client.add(content: content, category: category, credentials: credentials)
                }
                showEditor = false
                self.editingMemory = nil
                isLoading = false
                await refresh(credentials)
            } catch {
                errorMessage = memoryErrorText(error)
                isLoading = false
            }
        }
    }

    private func applyTidy(credentials: AppServerCredentials) {
        Task {
            isLoading = true
            do {
                _ = try await client.tidy(credentials: credentials)
                tidyPreview = nil
                showingHistory = true
                isLoading = false
                await refresh(credentials)
            } catch {
                errorMessage = memoryErrorText(error)
                isLoading = false
            }
        }
    }

    private func forget(_ item: AppServerMemoryItem, credentials: AppServerCredentials) {
        Task {
            do {
                try await client.forget(id: item.id, credentials: credentials)
                await refresh(credentials)
                showingHistory = true
            } catch {
                errorMessage = memoryErrorText(error)
            }
        }
    }

    private func restore(_ change: AppServerMemoryChange, credentials: AppServerCredentials) {
        Task {
            do {
                try await client.restore(id: change.id, credentials: credentials)
                await refresh(credentials)
            } catch {
                errorMessage = memoryErrorText(error)
            }
        }
    }

    private func memoryErrorText(_ error: Error) -> String {
        if let error = error as? AppServerMemoryClientError {
            switch error {
            case .unauthorized: return "The app-server token is no longer valid. Pair again in Settings."
            case .connection: return "Could not reach the app server. Check the network and server status."
            case .server: return "The app server could not complete the request."
            case .invalidResponse: return "The app server returned an unexpected response."
            }
        }
        if let error = error as? AppServerConnectionError {
            switch error {
            case .invalidToken: return "The app-server token is invalid."
            case .authenticationDisabled: return "Authentication must be enabled on the app server."
            case .insecureRemoteURL: return "Use HTTPS when connecting outside a trusted private network."
            case .invalidURL: return "The app-server address is invalid."
            default: return "Could not verify the app-server connection."
            }
        }
        return "Something went wrong while loading memory."
    }
}

// MARK: - App-server pairing

struct AppServerPairingView: View {
    var onChanged: (() -> Void)? = nil

    @State private var baseURL = ""
    @State private var token = ""
    @State private var isChecking = false
    @State private var statusMessage: String?
    @State private var isConnected = false
    @State private var hasSavedPairing = false

    var body: some View {
        Form {
            Section {
                TextField("Server address", text: $baseURL)
                    .textInputAutocapitalization(.never)
                    .keyboardType(.URL)
                    .autocorrectionDisabled()
                SecureField("Bearer token", text: $token)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                if hasSavedPairing {
                    Label("A server is already paired. Enter the token again to replace it.", systemImage: "lock.fill")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            } header: {
                Text("Python app server")
            } footer: {
                Text("Use the address shown by nanomuse serve. The server token is different from your nanoMuse Cloud key. HTTP is allowed only on a trusted private network; use HTTPS for remote access.")
            }

            Section {
                Button {
                    verifyAndSave()
                } label: {
                    HStack {
                        if isChecking { ProgressView() }
                        Text(isChecking ? "Checking…" : "Verify and save")
                    }
                }
                .disabled(isChecking || baseURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || token.isEmpty)

                if hasSavedPairing {
                    Button("Disconnect app server", role: .destructive) {
                        if AppServerCredentialStore.clear() {
                            hasSavedPairing = false
                            isConnected = false
                            token = ""
                            statusMessage = "Disconnected. Local Markdown files remain on this device."
                            onChanged?()
                        } else {
                            statusMessage = "Could not remove the saved server credentials."
                        }
                    }
                }
            }

            if let statusMessage {
                Section("Connection status") {
                    Text(statusMessage)
                        .font(.footnote)
                        .foregroundStyle(isConnected ? .green : .secondary)
                }
            }
        }
        .navigationTitle("App server")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            if let saved = AppServerCredentialStore.load() {
                baseURL = saved.baseURL
                hasSavedPairing = true
            }
        }
    }

    private func verifyAndSave() {
        isChecking = true
        statusMessage = nil
        isConnected = false
        let candidate = AppServerCredentials(baseURL: baseURL, token: token)
        Task {
            do {
                let version = try await AppServerConnectionClient.check(baseURL: candidate.baseURL, token: candidate.token)
                guard AppServerCredentialStore.save(candidate) else {
                    statusMessage = "The connection works, but iOS could not securely save the credentials."
                    isChecking = false
                    return
                }
                baseURL = (try? AppServerConnectionClient.normalizedBaseURL(candidate.baseURL)) ?? candidate.baseURL
                token = ""
                hasSavedPairing = true
                isConnected = true
                statusMessage = version.isEmpty ? "Connected and saved securely." : "Connected to app server (\(version)) and saved securely."
                onChanged?()
            } catch let error as AppServerConnectionError {
                switch error {
                case .invalidURL: statusMessage = "Enter a valid server address."
                case .insecureRemoteURL: statusMessage = "Use HTTPS for remote servers. HTTP is allowed only on a trusted private network."
                case .unreachable: statusMessage = "Could not reach the server. Check the address and network."
                case .notPersonalAgentServer: statusMessage = "This address did not respond as a Personal Agent app server."
                case .authenticationDisabled: statusMessage = "Authentication is disabled. Enable server authentication before pairing."
                case .invalidToken: statusMessage = "The bearer token was rejected."
                case .serverError: statusMessage = "The server returned an unexpected error."
                }
            } catch {
                statusMessage = "Could not verify the server connection."
            }
            isChecking = false
        }
    }
}

// MARK: - Data Model

private struct MemoryFileItem: Identifiable {
    let name: String
    let isGlobal: Bool
    let modifiedDate: String
    let fileSize: String
    let preview: String
    var id: String { name }
}

// MARK: - Memory File Edit View

private struct MemoryFileEditView: View {
    let fileName: String
    let isGlobal: Bool
    @State private var content: String = ""
    @State private var hasChanges = false
    @State private var saveError: String?
    /// One-shot suppression flag so `content = …` driven by external
    /// refreshes (onAppear / inbound sync) doesn't trip the
    /// `onChange { hasChanges = true }` and leave the Save button stuck.
    @State private var suppressNextChange = false

    private var fileURL: URL {
        AIChatViewModel.minisMemoryPersistentDir.appendingPathComponent(fileName)
    }

    var body: some View {
        VStack(spacing: 0) {
            if isGlobal {
                Text("Persistent instructions and preferences visible to the agent in every session. You can edit it here, or just ask the agent to help organize and update this memory.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 8)
            }

            if let saveError {
                Text(saveError)
                    .foregroundStyle(.red)
                    .font(.caption)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 16)
                    .padding(.bottom, 4)
            }

            TextEditor(text: $content)
                .font(.system(.caption, design: .monospaced))
                .padding(.horizontal, 12)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .onChange(of: content) { _ in
                    if suppressNextChange {
                        suppressNextChange = false
                    } else {
                        hasChanges = true
                    }
                }
        }
        // Daily-log path renders only the TextEditor inside the VStack —
        // without an explicit container max-height the TextEditor's
        // intrinsic content size collapses to 0 on iOS 26 and the file
        // body never appears (user screenshot 2026-05-23 17:02 — fully
        // blank pane under "2026-05-21.md" nav title). Anchor the VStack
        // to the available space so the TextEditor has somewhere to live.
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .navigationTitle(fileName)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            // [T-global-memory-save-always-visible] Save is ALWAYS visible
            // once the editor is open. Previously it was gated on `hasChanges`,
            // which only flips via `onChange(of: content)`. On macOS a paste
            // (and some drag/IME inserts) doesn't reliably fire that onChange
            // until the next keystroke, so the button stayed hidden and the
            // user had to press Return to reveal it. Keeping it always present
            // sidesteps every input-source quirk. `save()` is a harmless
            // no-op rewrite when nothing changed.
            ToolbarItem(placement: .topBarTrailing) {
                Button("Save") { save() }
            }
        }
        .onAppear {
            let fm = FileManager.default
            let exists = fm.fileExists(atPath: fileURL.path)
            let attrs = try? fm.attributesOfItem(atPath: fileURL.path)
            let sz = (attrs?[.size] as? Int) ?? -1
            let raw = (try? String(contentsOf: fileURL, encoding: .utf8)) ?? ""
            AppLogger(category: "MemoryEdit").info("[MemoryEdit] onAppear file=\(fileName) isGlobal=\(isGlobal) exists=\(exists) bytes=\(sz) contentChars=\(raw.count) path=\(fileURL.path)")
            suppressNextChange = true
            content = raw
            hasChanges = false
        }
        // Inbound sync / tool writes may update this file while the user is
        // viewing it. Re-read from disk so the editor doesn't stay stuck on
        // a stale snapshot. If the user has unsaved local edits we skip the
        // refresh to avoid clobbering their typing — they keep editing the
        // pre-merge text and can decide later whether to overwrite. The
        // post on .save() will fire this listener too, but hasChanges is
        // already false at that point so re-reading is a harmless no-op.
        .onReceive(NotificationCenter.default.publisher(for: .memoryFilesDidChange)) { _ in
            guard !hasChanges else { return }
            let fresh = (try? String(contentsOf: fileURL, encoding: .utf8)) ?? ""
            if fresh != content {
                suppressNextChange = true
                content = fresh
            }
        }
    }

    private func save() {
        let fm = FileManager.default
        try? fm.createDirectory(at: AIChatViewModel.minisMemoryPersistentDir, withIntermediateDirectories: true)
        do {
            try content.data(using: .utf8)?.write(to: fileURL)
            hasChanges = false
            saveError = nil
            // [T-toast-feedback] Confirm the save succeeded — the screen
            // doesn't dismiss or change, so without this the user gets no
            // signal that the write landed.
            MinisToast.show(AppLocalized("Saved"))
            // Enqueue for iCloud v2 sync. GLOBAL.md uses its own singleton
            // record; per-day logs use the dateKey from the filename.
            if isGlobal {
                Task {
                    await ChatStore.shared.markDirty(recordType: "MemoryGlobalV2",
                                                     recordId: "memory-global")
                }
            } else {
                let stem = (fileName as NSString).deletingPathExtension
                Task {
                    await ChatStore.shared.markDirty(recordType: "MemoryDailyV2",
                                                     recordId: stem)
                }
            }
            NotificationCenter.default.post(name: .memoryFilesDidChange, object: nil)
        } catch {
            saveError = error.localizedDescription
        }
    }
}

extension Notification.Name {
    /// Posted after a memory file (GLOBAL.md or daily log) is written
    /// locally — either by the user editing in MemoryManagementView, by
    /// memory_write tool, or by an inbound iCloud sync merge. Observers
    /// can use this to refresh their in-memory snapshot of memory files.
    static let memoryFilesDidChange = Notification.Name("io.github.nanomuse.app.memoryFilesDidChange")
}
