"use strict";

const PAGE_SIZE = 10;
const CLUSTER_REFRESH_MS = 2000;
const MAX_REQUESTS_SHOWN = 12;
const BURST_SIZE = 20;
const SEVERITY = { passing: 0, warning: 1, critical: 2 };

const state = {
    query: null,
    offset: 0,
    total: 0,
    lastAnswer: null,
    requests: [],
    answersByNode: new Map(),
};

const element = (id) => document.getElementById(id);

function create(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
}

async function call(path) {
    const started = performance.now();
    let response;
    try {
        response = await fetch(path, { headers: { Accept: "application/json" }, cache: "no-store" });
    } catch (error) {
        const failed = { path, status: 0, node: null, upstream: null, ms: Math.round(performance.now() - started), body: null };
        record(failed);
        return failed;
    }
    const body = await response.json().catch(() => null);
    const answer = {
        path,
        status: response.status,
        node: response.headers.get("X-Node"),
        upstream: lastUpstream(response.headers.get("X-Upstream")),
        ms: Math.round(performance.now() - started),
        body,
    };
    record(answer);
    return answer;
}

function lastUpstream(header) {
    if (!header) return null;
    const tried = header.split(",");
    return tried[tried.length - 1].trim();
}

function record(answer) {
    state.lastAnswer = answer;
    state.requests.unshift({ ...answer, at: new Date() });
    state.requests.length = Math.min(state.requests.length, MAX_REQUESTS_SHOWN);
    if (answer.status > 0 && answer.status < 500) {
        const node = answer.node || "unknown";
        state.answersByNode.set(node, (state.answersByNode.get(node) || 0) + 1);
    }
    renderRequests();
    renderDistribution();
    highlightAnsweringInstance();
}

function errorMessage(answer) {
    if (answer.status === 0) return "The gateway could not be reached.";
    if (answer.body && answer.body.message) return answer.body.message;
    return "Request failed with status " + answer.status + ".";
}

function showMessage(text) {
    const box = element("message");
    box.textContent = text || "";
    box.hidden = !text;
}

async function loadFilters() {
    const answer = await call("/search/filters");
    if (answer.status !== 200 || !answer.body) return;
    fillSelect(element("language"), answer.body.languages || [], (value) => value.toUpperCase());
    fillSelect(element("year"), answer.body.years || [], String);
}

function fillSelect(select, values, label) {
    const selected = select.value;
    select.length = 1;
    for (const value of values) {
        const option = create("option", null, label(value));
        option.value = value;
        select.append(option);
    }
    select.value = values.map(String).includes(selected) ? selected : "";
}

function currentQuery() {
    const query = new URLSearchParams();
    query.set("q", element("q").value.trim());
    for (const name of ["author", "language", "year"]) {
        const value = element(name).value.trim();
        if (value) query.set(name, value);
    }
    return query;
}

async function search(offset) {
    if (!state.query) return;
    const query = new URLSearchParams(state.query);
    query.set("offset", String(offset));
    query.set("limit", String(PAGE_SIZE));
    const answer = await call("/search?" + query);
    if (answer.status !== 200 || !answer.body) {
        showMessage(errorMessage(answer));
        return;
    }
    showMessage(null);
    state.offset = answer.body.offset;
    state.total = answer.body.total;
    renderResults(answer);
}

function renderResults(answer) {
    const body = answer.body;
    element("results-card").hidden = false;
    element("results-title").textContent = body.total === 1 ? "1 book found" : body.total + " books found";
    element("results-meta").textContent = describeAnswer(answer);
    const list = element("results");
    list.replaceChildren();
    if (body.results.length === 0) {
        list.append(create("li", "details", "No books match this search."));
    }
    for (const book of body.results) {
        const item = create("li");
        item.append(create("div", "title", book.title), create("div", "details", bookDetails(book)));
        item.addEventListener("click", () => {
            list.querySelectorAll("li.selected").forEach((selected) => selected.classList.remove("selected"));
            item.classList.add("selected");
            openBook(book.book_id);
        });
        list.append(item);
    }
    const last = Math.min(body.offset + body.results.length, body.total);
    element("page-info").textContent = body.total === 0 ? "" : (body.offset + 1) + "–" + last + " of " + body.total;
    element("previous").disabled = body.offset === 0;
    element("next").disabled = body.offset + PAGE_SIZE >= body.total;
}

function bookDetails(book) {
    const parts = [book.author];
    if (book.language) parts.push(book.language.toUpperCase());
    if (book.year) parts.push(String(book.year));
    parts.push("#" + book.book_id);
    return parts.join(" · ");
}

function describeAnswer(answer) {
    const node = answer.node ? "answered by " + answer.node : "node unknown";
    return node + " in " + answer.ms + " ms";
}

async function openBook(bookId) {
    const answer = await call("/books/" + encodeURIComponent(bookId));
    const card = element("book-card");
    const fields = element("book");
    fields.replaceChildren();
    card.hidden = false;
    if (answer.status !== 200 || !answer.body) {
        fields.append(create("dt", null, "Error"), create("dd", null, errorMessage(answer)));
        element("book-meta").textContent = "";
        return;
    }
    const book = answer.body;
    const rows = [
        ["Title", book.title],
        ["Author", book.author],
        ["Language", book.language ? book.language.toUpperCase() : "Unknown"],
        ["Year", book.year ? String(book.year) : "Unknown"],
        ["Book id", String(book.book_id)],
    ];
    for (const [label, value] of rows) fields.append(create("dt", null, label), create("dd", null, value));
    element("book-meta").textContent = describeAnswer(answer);
    card.scrollIntoView({ behavior: "smooth", block: "nearest" });
}

async function refreshCluster() {
    let instances;
    try {
        const response = await fetch("/cluster/search", { cache: "no-store" });
        if (!response.ok) throw new Error("status " + response.status);
        instances = (await response.json()).map(toInstance);
    } catch (error) {
        const message = element("cluster-message");
        message.textContent = "The cluster state is not available (" + error.message + ").";
        message.hidden = false;
        return;
    }
    element("cluster-message").hidden = true;
    element("cluster-updated").textContent = "updated " + new Date().toLocaleTimeString();
    renderInstances(instances.sort((a, b) => a.id.localeCompare(b.id)));
}

function toInstance(entry) {
    const service = entry.Service || {};
    const checks = entry.Checks || [];
    const status = checks.reduce((worst, check) =>
        (SEVERITY[check.Status] ?? 2) > (SEVERITY[worst] ?? 0) ? check.Status : worst, "passing");
    const serviceCheck = checks.find((check) => check.ServiceID === service.ID) || {};
    return {
        id: service.ID || "unknown",
        node: (service.Meta && service.Meta.node) || (entry.Node && entry.Node.Node) || "unknown",
        address: service.Address + ":" + service.Port,
        status,
        readiness: readinessOf(serviceCheck.Output),
    };
}

function readinessOf(output) {
    if (!output) return null;
    const start = output.indexOf("{");
    if (start < 0) return null;
    try {
        return JSON.parse(output.slice(start));
    } catch (error) {
        return null;
    }
}

function renderInstances(instances) {
    const list = element("instances");
    list.replaceChildren();
    if (instances.length === 0) {
        list.append(create("li", "instance-detail", "No search instance is registered."));
        return;
    }
    for (const instance of instances) {
        const item = create("li");
        item.dataset.node = instance.node;
        item.dataset.address = instance.address;
        const label = instance.status === "passing" ? "ready" : instance.status === "warning" ? "warning" : "not ready";
        item.append(
            create("span", "dot " + instance.status),
            create("span", "instance-name", instance.id),
            create("span", "badge " + instance.status, label),
            create("span", "instance-detail", instanceDetail(instance)),
        );
        list.append(item);
    }
    highlightAnsweringInstance();
}

function instanceDetail(instance) {
    const parts = [instance.node, instance.address];
    const readiness = instance.readiness;
    if (readiness) {
        if (readiness.books !== undefined) parts.push(readiness.books + " books");
        if (!readiness.ready && readiness.reason) parts.push(readiness.reason);
    } else if (instance.status !== "passing") {
        parts.push("not answering");
    }
    return parts.join(" · ");
}

function highlightAnsweringInstance() {
    const answer = state.lastAnswer;
    const items = [...element("instances").children];
    const byAddress = answer && answer.upstream ? items.filter((item) => item.dataset.address === answer.upstream) : [];
    const answered = byAddress.length > 0 ? byAddress : items.filter((item) => answer && item.dataset.node === answer.node);
    for (const item of items) item.classList.toggle("answered", answered.includes(item));
}

function renderRequests() {
    const body = element("requests");
    body.replaceChildren();
    for (const request of state.requests) {
        const row = create("tr");
        const status = create("td", request.status >= 400 || request.status === 0 ? "status-error" : null,
            request.status === 0 ? "failed" : String(request.status));
        const path = create("td", "request", request.path);
        path.title = request.path;
        row.append(create("td", null, request.at.toLocaleTimeString()), path,
            create("td", null, request.node || "–"), status, create("td", null, String(request.ms)));
        body.append(row);
    }
}

function renderDistribution() {
    const list = element("distribution");
    list.replaceChildren();
    const counts = [...state.answersByNode.entries()].sort((a, b) => a[0].localeCompare(b[0]));
    const highest = Math.max(1, ...counts.map(([, count]) => count));
    for (const [node, count] of counts) {
        const bar = create("div", "bar");
        bar.style.width = Math.round(100 * count / highest) + "%";
        const track = create("div");
        track.append(bar);
        const item = create("li");
        item.append(create("span", null, node), track, create("span", null, String(count)));
        list.append(item);
    }
}

async function burst() {
    const button = element("burst");
    button.disabled = true;
    state.answersByNode.clear();
    const query = state.query ? new URLSearchParams(state.query) : new URLSearchParams({ q: "the" });
    query.set("limit", "1");
    try {
        for (let i = 0; i < BURST_SIZE; i++) await call("/search?" + query);
    } finally {
        button.disabled = false;
    }
}

element("search-form").addEventListener("submit", (event) => {
    event.preventDefault();
    if (!element("q").value.trim()) return;
    state.query = currentQuery().toString();
    element("book-card").hidden = true;
    search(0);
});
element("previous").addEventListener("click", () => search(Math.max(0, state.offset - PAGE_SIZE)));
element("next").addEventListener("click", () => search(state.offset + PAGE_SIZE));
element("close-book").addEventListener("click", () => { element("book-card").hidden = true; });
element("burst").addEventListener("click", burst);

loadFilters();
refreshCluster();
setInterval(refreshCluster, CLUSTER_REFRESH_MS);
