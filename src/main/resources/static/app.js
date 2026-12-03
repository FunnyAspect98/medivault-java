"use strict";

const CATEGORIES = ["Prescriptions", "Lab Reports", "Medical Certificates", "Discharge Summaries",
  "Scan and Imaging Reports", "Vaccination Records", "Other Documents"];
const MAX_BYTES = 10 * 1024 * 1024;
const TYPES = ["application/pdf", "image/jpeg", "image/png"];
const ACTIONS = {
  DOCUMENT_UPLOADED: "Uploaded", DOCUMENT_DOWNLOADED: "Opened or downloaded", DOCUMENT_DELETED: "Deleted",
  SHARE_GRANTED: "Access granted", SHARE_REVOKED: "Access revoked", SHARE_DOWNLOADED: "Shared file opened",
  ROLE_CHANGED: "Role changed",
};

const app = document.getElementById("app");
const dialog = document.getElementById("dialog");
let user = null;
let previewUrl = null;
let renderId = 0;

/* ---------- helpers ---------- */

// Builds DOM nodes. Text is always inserted as text, so user data can never run as HTML.
function el(tag, attrs, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(attrs || {})) {
    if (value === undefined || value === null || value === false) continue;
    if (key.startsWith("on")) node.addEventListener(key.slice(2), value);
    else if (key === "class") node.className = value;
    else node.setAttribute(key, value === true ? "" : value);
  }
  node.append(...children.flat(Infinity).filter((child) => child !== null && child !== undefined && child !== false));
  return node;
}

async function api(path, options = {}) {
  let response;
  try {
    response = await fetch(path, { credentials: "same-origin", ...options });
  } catch {
    throw new Error("Cannot reach the MediVault server. Check your connection.");
  }
  if (response.status === 401 && user) {
    user = null;
    dialog.close();
    render();
    throw new Error("Your session ended. Please sign in again.");
  }
  if (!response.ok) {
    const body = await response.json().catch(() => ({}));
    const error = new Error(body.message || `The request failed (${response.status}).`);
    error.status = response.status;
    throw error;
  }
  if (options.blob) return response.blob();
  return (response.headers.get("content-type") || "").includes("json") ? response.json() : null;
}

const sendJson = (path, method, data) =>
  api(path, { method, headers: { "Content-Type": "application/json" }, body: JSON.stringify(data) });

let toastTimer;
function toast(message) {
  const box = document.getElementById("toast");
  box.textContent = message;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { box.textContent = ""; }, 4000);
}

const pad = (n) => String(n).padStart(2, "0");
const localDate = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
const formatSize = (bytes) => bytes >= 1048576 ? `${(bytes / 1048576).toFixed(1)} MB` : `${Math.max(1, Math.round(bytes / 1024))} KB`;
// Date-only values are read at midday so the time zone cannot move them to another day.
const formatDate = (value) => new Date(value.length === 10 ? `${value}T12:00:00` : value)
  .toLocaleDateString(undefined, { day: "numeric", month: "short", year: "numeric" });
const formatTime = (value) => new Date(value).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" });
const titleCase = (value) => value[0] + value.slice(1).toLowerCase();

const field = (label, control, className) => el("label", { class: className }, label, control);
const input = (name, attrs) => el("input", { name, ...attrs });
const button = (label, onclick, className) => el("button", { type: "button", class: className, onclick }, label);
const heading = (title, subtitle, action) =>
  el("div", { class: "head" }, el("div", null, el("h1", null, title), el("p", { class: "muted" }, subtitle)), action);
const empty = (text, action) => el("div", { class: "card empty" }, el("p", { class: "muted" }, text), action);
const brand = () => el("div", { class: "brand" }, el("img", { src: "logo.svg", alt: "" }), "MediVault");
const facts = (rows) => el("dl", null, rows.map(([term, value]) => [el("dt", null, term), el("dd", null, value)]));

// A form that shows server errors inline and cannot be submitted twice.
function form(onSubmit, submitLabel, children, extraButtons = []) {
  const error = el("p", { class: "form-error", role: "alert" });
  const submit = el("button", { type: "submit" }, submitLabel);
  return el("form", {
    onsubmit: async (event) => {
      event.preventDefault();
      const node = event.target;
      error.textContent = "";
      submit.disabled = true;
      try {
        await onSubmit(new FormData(node), node);
      } catch (problem) {
        error.textContent = problem.message;
      } finally {
        submit.disabled = false;
      }
    },
  }, children, error, el("div", { class: "actions" }, submit, extraButtons));
}

function openDialog(large, ...children) {
  dialog.className = large ? "large" : "";
  dialog.replaceChildren(...children);
  dialog.showModal();
}

function confirmAction(title, text, label, action) {
  openDialog(false, el("h2", null, title), el("p", { class: "muted" }, text),
    form(async () => { await action(); dialog.close(); }, label, [],
      [button("Cancel", () => dialog.close(), "secondary")]));
}

async function saveFile(url, filename) {
  try {
    const objectUrl = URL.createObjectURL(await api(url, { blob: true }));
    el("a", { href: objectUrl, download: filename }).click();
    setTimeout(() => URL.revokeObjectURL(objectUrl), 10000);
  } catch (problem) {
    toast(problem.message);
  }
}

function releasePreview() {
  if (previewUrl) URL.revokeObjectURL(previewUrl);
  previewUrl = null;
}

function previewNode(blob, name) {
  releasePreview();
  previewUrl = URL.createObjectURL(blob);
  return blob.type.startsWith("image/")
    ? el("img", { src: previewUrl, alt: name })
    : el("iframe", { src: previewUrl, title: name });
}

/* ---------- sign in ---------- */

function authView(mode = "login") {
  const registering = mode === "register";
  const fields = [
    registering && field("Full name", input("name", { required: true, maxlength: 100, autocomplete: "name" })),
    field("Email address", input("email", { type: "email", required: true, maxlength: 254, autocomplete: "email" })),
    field("Password", input("password", { type: "password", required: true, minlength: 8, maxlength: 72, autocomplete: registering ? "new-password" : "current-password" })),
    registering && field("Confirm password", input("confirm", { type: "password", required: true, maxlength: 72, autocomplete: "new-password" })),
  ];
  const submit = async (data) => {
    const body = { email: data.get("email").trim(), password: data.get("password") };
    if (registering) {
      if (data.get("confirm") !== body.password) throw new Error("Passwords do not match.");
      body.name = data.get("name").trim();
    }
    user = await sendJson(`/api/auth/${mode}`, "POST", body);
    history.replaceState(null, "", "#/dashboard");
    render();
  };
  app.replaceChildren(el("div", { class: "auth" },
    el("section", { class: "hero" }, brand(), el("h1", null, "Your health records, in one secure place."),
      el("ul", null, el("li", null, "Keep prescriptions, reports and certificates together"),
        el("li", null, "Share a document with a doctor, and revoke it any time"),
        el("li", null, "See who opened your records"))),
    el("main", { class: "auth-panel" }, el("div", { class: "auth-box" }, brand(),
      el("div", null, el("h1", null, registering ? "Create your account" : "Sign in to your vault"),
        el("p", { class: "muted" }, registering ? "Use a password of at least 8 characters." : "Access your medical documents.")),
      form(submit, registering ? "Create account" : "Sign in", fields),
      el("p", { class: "muted" }, registering ? "Already have an account? " : "New to MediVault? ",
        button(registering ? "Sign in" : "Create account", () => authView(registering ? "login" : "register"), "link"))))));
}

/* ---------- pages ---------- */

const uploadLink = () => el("a", { class: "button", href: "#/upload" }, "Upload document");

function documentRow(doc) {
  return el("article", { class: "card row" },
    el("div", { class: "info" }, el("a", { href: `#/document/${doc.id}` }, el("strong", null, doc.title)),
      el("p", { class: "muted small" }, [formatDate(doc.documentDate), doc.provider, `${doc.fileType} · ${formatSize(doc.size)}`].filter(Boolean).join(" · ")),
      el("span", { class: "badge" }, doc.category)),
    el("div", { class: "actions" },
      el("a", { class: "button secondary", href: `#/document/${doc.id}` }, "View"),
      button("Download", () => saveFile(`/api/documents/${doc.id}/download`, doc.filename), "secondary"),
      button("Share", () => shareDialog(doc), "secondary")));
}

async function dashboardPage() {
  const docs = await api("/api/documents");
  const count = (name) => docs.filter((d) => d.category === name).length;
  const stats = [["Total documents", docs.length], ["Prescriptions", count("Prescriptions")],
    ["Lab reports", count("Lab Reports")], ["Vaccinations", count("Vaccination Records")]];
  const recent = [...docs].sort((a, b) => b.uploadDate.localeCompare(a.uploadDate)).slice(0, 5);
  return [heading(`Hello, ${user.name}`, formatDate(localDate(new Date())), uploadLink()),
    el("div", { class: "stats" }, stats.map(([label, value]) =>
      el("div", { class: "card stat" }, el("strong", null, String(value)), el("span", { class: "muted" }, label)))),
    el("h2", null, "Recently uploaded"),
    recent.length
      ? el("div", { class: "list" }, recent.map(documentRow))
      : empty("Your vault is empty. Upload your first medical document.", uploadLink())];
}

async function documentsPage() {
  const docs = await api("/api/documents");
  const search = input("search", { type: "search", placeholder: "Search title, doctor or notes", "aria-label": "Search documents" });
  const category = el("select", { "aria-label": "Category" }, el("option", { value: "" }, "All categories"), CATEGORIES.map((c) => el("option", null, c)));
  const order = el("select", { "aria-label": "Sort order" }, el("option", { value: "new" }, "Newest first"), el("option", { value: "old" }, "Oldest first"));
  const list = el("div", { class: "list" });
  const update = () => {
    const term = search.value.trim().toLowerCase();
    const shown = docs.filter((d) => (!category.value || d.category === category.value)
        && [d.title, d.provider, d.notes, d.filename].join(" ").toLowerCase().includes(term))
      .sort((a, b) => (order.value === "new" ? 1 : -1) * b.documentDate.localeCompare(a.documentDate));
    list.replaceChildren(...(shown.length
      ? [el("p", { class: "muted small" }, `Showing ${shown.length} of ${docs.length}`), ...shown.map(documentRow)]
      : [empty(docs.length ? "No documents match your search." : "No documents yet.", !docs.length && uploadLink())]));
  };
  search.addEventListener("input", update);
  category.addEventListener("change", update);
  order.addEventListener("change", update);
  update();
  return [heading("My documents", "Search and manage your medical records.", uploadLink()),
    el("div", { class: "toolbar" }, search, category, order), list];
}

function metadataFields(doc = {}) {
  const categories = doc.category && !CATEGORIES.includes(doc.category) ? [...CATEGORIES, doc.category] : CATEGORIES;
  return el("div", { class: "grid2" },
    field("Document title", input("title", { required: true, maxlength: 200, value: doc.title })),
    field("Category", el("select", { name: "category", required: true }, el("option", { value: "" }, "Select a category"),
      categories.map((c) => el("option", { selected: c === doc.category }, c)))),
    field("Hospital or doctor (optional)", input("provider", { maxlength: 200, value: doc.provider })),
    field("Document date", input("documentDate", { type: "date", required: true, max: localDate(new Date()), value: doc.documentDate })),
    field("Notes (optional, up to 500 characters)", el("textarea", { name: "notes", maxlength: 500 }, doc.notes || ""), "wide"));
}

async function uploadPage() {
  const picker = input("file", { type: "file", accept: ".pdf,.jpg,.jpeg,.png", "aria-label": "Medical document file" });
  const drop = el("div", { class: "drop" }, el("strong", null, "Drop a file here, or choose one"),
    el("span", { class: "muted small" }, "PDF, JPG or PNG, up to 10 MB"), picker);
  drop.addEventListener("click", (event) => { if (event.target !== picker) picker.click(); });
  drop.addEventListener("dragover", (event) => { event.preventDefault(); drop.classList.add("over"); });
  drop.addEventListener("dragleave", () => drop.classList.remove("over"));
  drop.addEventListener("drop", (event) => {
    event.preventDefault();
    drop.classList.remove("over");
    if (event.dataTransfer.files.length) picker.files = event.dataTransfer.files;
  });
  const submit = async (data) => {
    const file = data.get("file");
    if (!file || !file.size) throw new Error("Choose a file to upload.");
    if (!TYPES.includes(file.type)) throw new Error("Choose a PDF, JPG or PNG file.");
    if (file.size > MAX_BYTES) throw new Error("The file must be 10 MB or smaller.");
    const created = await api("/api/documents", { method: "POST", body: data });
    toast("Document uploaded.");
    location.hash = `#/document/${created.id}`;
  };
  return [heading("Upload document", "Add a record to your private vault."),
    el("div", { class: "card" }, form(submit, "Upload document", [drop, metadataFields()]))];
}

async function findDocument(id) {
  const doc = (await api("/api/documents")).find((d) => String(d.id) === id);
  if (!doc) throw new Error("Document not found.");
  return doc;
}

async function documentPage(id) {
  const doc = await findDocument(id);
  const url = `/api/documents/${doc.id}/download`;
  const preview = el("section", { class: "card preview" }, el("p", { class: "muted" }, "Loading preview…"));
  api(url, { blob: true }).then((blob) => { if (preview.isConnected) preview.replaceChildren(previewNode(blob, doc.filename)); })
    .catch((problem) => preview.replaceChildren(el("p", { class: "muted" }, problem.message)));
  const remove = () => confirmAction("Delete this document?",
    `"${doc.title}" and every share of it will be removed permanently.`, "Delete permanently", async () => {
      await api(`/api/documents/${doc.id}`, { method: "DELETE" });
      toast("Document deleted.");
      location.hash = "#/documents";
    });
  return [heading(doc.title, "Document details", el("div", { class: "actions" },
      button("Download", () => saveFile(url, doc.filename), "secondary"),
      button("Share", () => shareDialog(doc)),
      el("a", { class: "button secondary", href: `#/edit/${doc.id}` }, "Edit"),
      button("Delete", remove, "danger"))),
    el("div", { class: "detail" }, preview, el("aside", { class: "list" },
      el("div", { class: "card" }, facts([["Category", doc.category], ["Document date", formatDate(doc.documentDate)],
        ["Uploaded", formatDate(doc.uploadDate)], ["Hospital or doctor", doc.provider || "Not provided"],
        ["File", doc.filename], ["Size", formatSize(doc.size)]])),
      el("div", { class: "card" }, el("h2", null, "Notes"), el("p", { class: "muted" }, doc.notes || "No notes."))))];
}

async function editPage(id) {
  const doc = await findDocument(id);
  const submit = async (data) => {
    await api(`/api/documents/${doc.id}`, { method: "PUT", body: new URLSearchParams(data) });
    toast("Details saved.");
    location.hash = `#/document/${doc.id}`;
  };
  return [heading("Edit document", "The stored file stays unchanged."),
    el("div", { class: "card" }, form(submit, "Save changes", metadataFields(doc),
      [el("a", { class: "button secondary", href: `#/document/${doc.id}` }, "Cancel")]))];
}

function shareDialog(doc) {
  const week = new Date(Date.now() + 7 * 86400000);
  const submit = async (data) => {
    const params = new URLSearchParams({ documentId: doc.id, recipientEmail: data.get("email").trim() });
    if (data.get("expires")) {
      const expires = new Date(data.get("expires"));
      if (expires <= new Date()) throw new Error("Choose a future date and time.");
      params.set("expiresAt", expires.toISOString());
    }
    await api(`/api/shares?${params}`, { method: "POST" });
    dialog.close();
    toast("Document shared with the doctor.");
  };
  openDialog(false, el("h2", null, "Share with a doctor"), el("p", { class: "muted" }, doc.title),
    form(submit, "Share", [
      field("Doctor's email address", input("email", { type: "email", required: true })),
      field("Access ends (clear for no end date)", input("expires", { type: "datetime-local", value: `${localDate(week)}T${pad(week.getHours())}:${pad(week.getMinutes())}` })),
    ], [button("Cancel", () => dialog.close(), "secondary")]));
}

async function sharedPage() {
  const doctor = user.role === "DOCTOR";
  const shares = await api(`/api/shares/${doctor ? "incoming" : "outgoing"}`);
  const view = async (share) => {
    try {
      const blob = await api(`/api/shares/${share.id}/download`, { blob: true });
      openDialog(true, el("h2", null, share.title), el("div", { class: "preview" }, previewNode(blob, share.filename)),
        button("Close", () => dialog.close(), "secondary"));
    } catch (problem) {
      toast(problem.message);
    }
  };
  const revoke = (share) => confirmAction("Revoke access?",
    `${share.recipientEmail} will no longer be able to open "${share.title}".`, "Revoke access", async () => {
      await api(`/api/shares/${share.id}`, { method: "DELETE" });
      toast("Access revoked.");
      render();
    });
  return [heading(doctor ? "Shared with me" : "Shared documents",
      doctor ? "Documents patients have chosen to share with you." : "Who can currently see your records."),
    shares.length ? el("div", { class: "list" }, shares.map((share) => el("article", { class: "card row" },
      el("div", { class: "info" }, el("strong", null, share.title),
        el("p", { class: "muted small" }, `${share.filename} · ${doctor ? `from ${share.patientEmail}` : `to ${share.recipientEmail}`}`),
        el("span", { class: "badge ok" }, share.expiresAt ? `Until ${formatTime(share.expiresAt)}` : "No end date")),
      el("div", { class: "actions" }, doctor
        ? [button("View", () => view(share), "secondary"), button("Download", () => saveFile(`/api/shares/${share.id}/download`, share.filename), "secondary")]
        : button("Revoke", () => revoke(share), "secondary")))))
      : empty("No active shares.")];
}

async function activityPage() {
  const events = await api("/api/activity");
  return [heading("Activity", "Your actions and access to your documents (latest 100)."),
    events.length ? el("div", { class: "list" }, events.map((event) => el("article", { class: "card row" },
      el("div", { class: "info" }, el("strong", null, ACTIONS[event.action] || event.action),
        el("p", { class: "muted small" }, [event.byYou ? "You" : event.actorName, event.documentTitle].filter(Boolean).join(" · "))),
      el("time", { class: "muted small", datetime: event.occurredAt }, formatTime(event.occurredAt)))))
      : empty("Nothing has happened yet.")];
}

async function usersPage() {
  if (user.role !== "ADMINISTRATOR") throw new Error("Administrator access required.");
  const users = await api("/api/admin/users");
  const row = (person) => {
    const select = el("select", { "aria-label": `Role for ${person.email}`, disabled: person.id === user.id },
      ["PATIENT", "DOCTOR", "ADMINISTRATOR"].map((role) => el("option", { value: role, selected: role === person.role }, titleCase(role))));
    select.addEventListener("change", () => {
      const next = select.value;
      select.value = person.role;
      confirmAction("Change role?", `${person.email} will become ${titleCase(next)}. Verify a doctor's identity before approving.`, "Change role", async () => {
        await sendJson(`/api/admin/users/${person.id}/role`, "PATCH", { role: next });
        toast("Role updated.");
        render();
      });
    });
    return el("article", { class: "card row" }, el("div", { class: "info" }, el("strong", null, person.name),
      el("p", { class: "muted small" }, person.email)), el("div", null, select));
  };
  return [heading("Users", "Approve doctors and manage roles."), el("div", { class: "list" }, users.map(row))];
}

async function profilePage() {
  const submit = async (data, node) => {
    if (data.get("newPassword") !== data.get("confirm")) throw new Error("The new passwords do not match.");
    await sendJson("/api/auth/password", "POST", { currentPassword: data.get("currentPassword"), newPassword: data.get("newPassword") });
    node.reset();
    toast("Password changed.");
  };
  const password = (label, name, autocomplete) => field(label, input(name, { type: "password", required: true, minlength: 8, maxlength: 72, autocomplete }));
  return [heading("Profile", "Your account details."),
    el("div", { class: "card" }, facts([["Name", user.name], ["Email", user.email], ["Role", titleCase(user.role)]])),
    el("div", { class: "card list" }, el("h2", null, "Change password"), form(submit, "Change password", [
      password("Current password", "currentPassword", "current-password"),
      password("New password", "newPassword", "new-password"),
      password("Confirm new password", "confirm", "new-password"),
    ]))];
}

/* ---------- routing ---------- */

const PAGES = {
  dashboard: dashboardPage, documents: documentsPage, upload: uploadPage, document: documentPage, edit: editPage,
  shared: sharedPage, activity: activityPage, users: usersPage, profile: profilePage,
};

async function render() {
  const current = ++renderId;
  releasePreview();
  if (!user) return authView();
  const [name = "dashboard", id] = location.hash.replace(/^#\//, "").split("/");
  const page = Object.hasOwn(PAGES, name) ? name : "dashboard";
  const active = ["document", "edit"].includes(page) ? "documents" : page;
  const links = [["dashboard", "Dashboard"], ["documents", "My documents"], ["upload", "Upload"],
    ["shared", user.role === "DOCTOR" ? "Shared with me" : "Shared"], ["activity", "Activity"],
    user.role === "ADMINISTRATOR" && ["users", "Users"], ["profile", "Profile"]].filter(Boolean);
  const content = el("main", null, el("p", { class: "muted" }, "Loading…"));
  app.replaceChildren(el("div", { class: "shell" }, el("header", { class: "sidebar" }, brand(),
    el("nav", { "aria-label": "Main" }, links.map(([key, label]) =>
      el("a", { href: `#/${key}`, "aria-current": key === active ? "page" : null }, label))),
    el("div", { class: "who" }, el("div", { class: "identity" }, el("strong", null, user.name), el("p", { class: "muted small" }, user.email)),
      button("Log out", logout, "secondary"))), content));
  try {
    const nodes = await PAGES[page](id);
    if (current === renderId) content.replaceChildren(...nodes);
  } catch (problem) {
    if (current === renderId && user) content.replaceChildren(empty(problem.message, button("Try again", render)));
  }
}

async function logout() {
  try {
    await api("/api/auth/logout", { method: "POST" });
  } catch (problem) {
    toast(problem.message);
    return;
  }
  user = null;
  history.replaceState(null, "", location.pathname);
  render();
}

dialog.addEventListener("close", () => dialog.replaceChildren());
window.addEventListener("hashchange", () => {
  if (!user) return;
  dialog.close();
  render();
});

api("/api/auth/me").then((me) => { user = me; }).catch((problem) => {
  if (problem.status !== 401) toast(problem.message);
}).finally(render);
