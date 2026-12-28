const PAGE_SIZE = 20;
let currentPage = 0;

function clearElement(el) {
    while (el.firstChild) {
        el.removeChild(el.firstChild);
    }
}

function createTextCell(text, className) {
    const td = document.createElement("td");
    if (className) {
        const span = document.createElement("span");
        span.className = className;
        span.textContent = text;
        td.appendChild(span);
    } else {
        td.textContent = text;
    }
    return td;
}

async function fetchJson(url, options) {
    const response = await fetch(url, options);
    const data = await response.json().catch(() => ({}));
    if (!response.ok) {
        throw new Error(data.error || `HTTP ${response.status}`);
    }
    return data;
}

async function refreshMetrics() {
    const data = await fetchJson("/metrics");
    const counts = data.countsByStatus || {};
    ["PENDING", "RUNNING", "RETRY_WAIT", "COMPLETED", "DEAD"].forEach((status) => {
        const el = document.getElementById(`count-${status}`);
        if (el) {
            el.textContent = String(counts[status] ?? 0);
        }
    });
    document.getElementById("count-WORKERS").textContent =
        `${data.aliveWorkers ?? 0} / ${data.knownWorkers ?? 0}`;
}

async function refreshWorkers() {
    const workers = await fetchJson("/workers");
    const tbody = document.getElementById("workers-body");
    clearElement(tbody);

    if (workers.length === 0) {
        const tr = document.createElement("tr");
        const td = createTextCell("No workers registered");
        td.colSpan = 3;
        tr.appendChild(td);
        tbody.appendChild(tr);
        return;
    }

    workers.forEach((w) => {
        const tr = document.createElement("tr");
        tr.appendChild(createTextCell(w.workerId));
        tr.appendChild(createTextCell(
            w.alive ? "ALIVE" : "DEAD",
            `badge ${w.alive ? "worker-alive" : "worker-dead"}`
        ));
        tr.appendChild(createTextCell((w.currentTasks || []).join(", ") || "-"));
        tbody.appendChild(tr);
    });
}

async function retryTask(taskId) {
    const feedback = document.getElementById("submit-feedback");
    try {
        await fetchJson(`/tasks/${encodeURIComponent(taskId)}/retry`, { method: "POST" });
        feedback.textContent = `Re-queued DEAD task ${taskId}`;
        await refreshAll();
    } catch (err) {
        feedback.textContent = `Retry failed: ${err.message}`;
    }
}

async function refreshTasks() {
    const status = document.getElementById("status-filter").value;
    const params = new URLSearchParams({
        page: String(currentPage),
        size: String(PAGE_SIZE)
    });
    if (status) {
        params.set("status", status);
    }

    const pageData = await fetchJson(`/tasks?${params.toString()}`);
    const tbody = document.getElementById("tasks-body");
    clearElement(tbody);

    const items = pageData.items || [];
    if (items.length === 0) {
        const tr = document.createElement("tr");
        const td = createTextCell("No tasks found");
        td.colSpan = 8;
        tr.appendChild(td);
        tbody.appendChild(tr);
    } else {
        items.forEach((task) => {
            const tr = document.createElement("tr");
            tr.appendChild(createTextCell(task.id));
            tr.appendChild(createTextCell(task.type));
            tr.appendChild(createTextCell(task.status, `badge status-${task.status}`));
            tr.appendChild(createTextCell(`${task.attempts}/${task.maxAttempts}`));
            tr.appendChild(createTextCell(task.owner || "-"));
            tr.appendChild(createTextCell(task.error || "-"));
            tr.appendChild(createTextCell(new Date(task.updatedAt).toLocaleTimeString()));

            const actionTd = document.createElement("td");
            if (task.status === "DEAD") {
                const btn = document.createElement("button");
                btn.type = "button";
                btn.textContent = "Retry";
                btn.addEventListener("click", () => retryTask(task.id));
                actionTd.appendChild(btn);
            } else {
                actionTd.textContent = "-";
            }
            tr.appendChild(actionTd);
            tbody.appendChild(tr);
        });
    }

    const totalPages = Math.max(1, Math.ceil((pageData.total || 0) / PAGE_SIZE));
    document.getElementById("page-info").textContent = `Page ${currentPage + 1} of ${totalPages}`;
    document.getElementById("prev-page").disabled = currentPage <= 0;
    document.getElementById("next-page").disabled = currentPage + 1 >= totalPages;
}

async function refreshAll() {
    const pollBadge = document.getElementById("poll-status");
    try {
        await Promise.all([refreshMetrics(), refreshWorkers(), refreshTasks()]);
        pollBadge.textContent = "Polling every 2s";
        pollBadge.className = "badge badge-live";
    } catch (err) {
        pollBadge.textContent = `Error: ${err.message}`;
        pollBadge.className = "badge worker-dead";
    }
}

document.getElementById("submit-form").addEventListener("submit", async (event) => {
    event.preventDefault();
    const feedback = document.getElementById("submit-feedback");
    const type = document.getElementById("task-type").value;
    const durationMs = Number(document.getElementById("task-duration").value);
    const failRate = Number(document.getElementById("task-fail-rate").value);
    const maxAttempts = Number(document.getElementById("task-max-attempts").value);

    try {
        const created = await fetchJson("/tasks", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({
                type,
                payload: { durationMs, failRate },
                maxAttempts
            })
        });
        feedback.textContent = `Submitted task ${created.id} (${created.status})`;
        await refreshAll();
    } catch (err) {
        feedback.textContent = `Submit failed: ${err.message}`;
    }
});

document.getElementById("status-filter").addEventListener("change", () => {
    currentPage = 0;
    refreshTasks();
});

document.getElementById("prev-page").addEventListener("click", () => {
    if (currentPage > 0) {
        currentPage -= 1;
        refreshTasks();
    }
});

document.getElementById("next-page").addEventListener("click", () => {
    currentPage += 1;
    refreshTasks();
});

refreshAll();
setInterval(refreshAll, 2000);
