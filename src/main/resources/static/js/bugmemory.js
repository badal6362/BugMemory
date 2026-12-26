(function () {
    "use strict";

    const SAMPLE_TRACES = {
        npe: [
            'java.lang.NullPointerException: Cannot invoke "DiscountRule.percent()" because "activeDiscount" is null',
            "\tat com.acme.checkout.PricingService.applyDiscount(PricingService.java:84)",
            "\tat com.acme.checkout.CartController.checkout(CartController.java:51)",
            "\tat org.springframework.web.servlet.FrameworkServlet.service(FrameworkServlet.java:885)",
            "\tat java.base/java.lang.Thread.run(Thread.java:1583)"
        ].join("\n"),
        secret: [
            "java.lang.IllegalStateException: Auth failed for user alice@example.com from 10.24.8.19 with key=ghp_1234567890abcdefghijklmnop",
            "\tat com.acme.auth.TokenValidator.verifyHeader(TokenValidator.java:42)",
            "\tat com.acme.auth.AuthFilter.doFilter(AuthFilter.java:78)"
        ].join("\n")
    };

    const TAB_TITLES = {
        search: "Search & Diagnose",
        explorer: "Bug Memory Explorer",
        ops: "Ingest & Security Lab"
    };

    function getCsrfHeaders() {
        const tokenMeta = document.querySelector('meta[name="_csrf"]');
        const headerMeta = document.querySelector('meta[name="_csrf_header"]');
        if (!tokenMeta || !headerMeta) {
            return {};
        }
        return { [headerMeta.getAttribute("content")]: tokenMeta.getAttribute("content") };
    }

    function activateTab(tabName) {
        document.querySelectorAll("[data-tab-target]").forEach(function (el) {
            el.classList.toggle("is-active", el.getAttribute("data-tab-target") === tabName);
        });
        document.querySelectorAll("[data-tab-panel]").forEach(function (panel) {
            panel.classList.toggle("bm-hidden", panel.getAttribute("data-tab-panel") !== tabName);
        });
        const breadcrumb = document.getElementById("header-breadcrumb-title");
        if (breadcrumb && TAB_TITLES[tabName]) {
            breadcrumb.textContent = TAB_TITLES[tabName];
        }
    }

    function initTabs() {
        const buttons = document.querySelectorAll("[data-tab-target]");
        const app = document.querySelector(".gh-app");
        const initialTab = app ? (app.getAttribute("data-active-tab") || "search") : "search";
        activateTab(initialTab);

        buttons.forEach(function (btn) {
            btn.addEventListener("click", function () {
                const target = btn.getAttribute("data-tab-target");
                if (target) activateTab(target);
            });
        });
    }

    function initSidebar() {
        const sidebar = document.getElementById("gh-sidebar");
        const collapseBtn = document.getElementById("sidebar-collapse-btn");
        const mobileBtn = document.getElementById("mobile-nav-btn");

        if (collapseBtn && sidebar) {
            collapseBtn.addEventListener("click", function () {
                sidebar.classList.toggle("is-collapsed");
            });
        }

        if (mobileBtn && sidebar) {
            mobileBtn.addEventListener("click", function () {
                sidebar.classList.toggle("is-open-mobile");
            });
        }

        document.querySelectorAll("[data-repo-pick]").forEach(function (btn) {
            btn.addEventListener("click", function () {
                const repo = btn.getAttribute("data-repo-pick") || "";
                const repoSel = document.getElementById("repository-select");
                const expSel = document.getElementById("explorer-repo-filter");
                const scopeLabel = document.getElementById("editor-scope-label");
                if (repoSel) repoSel.value = repo;
                if (expSel) {
                    expSel.value = repo;
                    expSel.dispatchEvent(new Event("change"));
                }
                if (scopeLabel) scopeLabel.textContent = repo || "All repos";
                document.querySelectorAll("[data-repo-pick]").forEach(function (b) {
                    b.classList.toggle("is-active", b === btn);
                });
            });
        });
    }

    function initEditorEnhancements() {
        const textarea = document.getElementById("stackTrace");
        const gutter = document.getElementById("trace-gutter");
        const sizeEl = document.getElementById("trace-size-indicator");
        const parseHint = document.getElementById("editor-parse-hint");
        const globalSearch = document.getElementById("global-command-search");
        const consoleToggle = document.getElementById("exec-console-toggle");
        const consoleBody = document.getElementById("exec-console-body");

        function updateGutterAndStats() {
            if (!textarea) return;
            const text = textarea.value || "";
            const lines = text ? text.split(/\r?\n/).length : 1;
            if (gutter) {
                const nums = [];
                for (let i = 1; i <= Math.max(8, lines); i++) nums.push(i);
                gutter.textContent = nums.join("\n");
            }
            if (sizeEl) {
                sizeEl.textContent = lines + " lines · " + text.length + " chars";
            }
            if (parseHint) {
                const m = text.match(/([A-Za-z0-9_.$]*(?:Exception|Error))\b/);
                parseHint.textContent = m ? m[1] : (text.trim() ? "Raw text" : "Ready");
            }
        }

        if (textarea) {
            textarea.addEventListener("input", updateGutterAndStats);
            textarea.addEventListener("scroll", function () {
                if (gutter) gutter.scrollTop = textarea.scrollTop;
            });
            updateGutterAndStats();
        }

        if (globalSearch) {
            globalSearch.addEventListener("keydown", function (e) {
                if (e.key === "Enter") {
                    e.preventDefault();
                    const expSearch = document.getElementById("explorer-search");
                    if (expSearch) {
                        expSearch.value = globalSearch.value;
                        activateTab("explorer");
                        expSearch.dispatchEvent(new Event("input"));
                    }
                }
            });
        }

        document.addEventListener("keydown", function (e) {
            const tag = e.target && e.target.tagName;
            if (e.key === "/" && tag !== "INPUT" && tag !== "TEXTAREA" && tag !== "SELECT") {
                e.preventDefault();
                if (textarea) textarea.focus();
            }
        });

        if (consoleToggle && consoleBody) {
            consoleToggle.addEventListener("click", function () {
                const hidden = consoleBody.classList.toggle("bm-hidden");
                consoleToggle.setAttribute("aria-expanded", String(!hidden));
            });
        }
    }

    function initMatchSelection() {
        const selectors = document.querySelectorAll("[data-match-select]");
        if (!selectors.length) return;
        selectors.forEach(function (btn) {
            btn.addEventListener("click", function () {
                const idx = btn.getAttribute("data-match-select");
                selectors.forEach(function (b) {
                    b.classList.toggle("is-selected", b === btn);
                });
                document.querySelectorAll("[data-match-detail]").forEach(function (el) {
                    el.classList.toggle("bm-hidden", el.getAttribute("data-match-detail") !== idx);
                });
                document.querySelectorAll("[data-match-evidence]").forEach(function (el) {
                    el.classList.toggle("bm-hidden", el.getAttribute("data-match-evidence") !== idx);
                });
            });
        });
    }

    function initMeters() {
        document.querySelectorAll(".bm-meter-fill[data-pct]").forEach(function (el) {
            const pct = Number.parseFloat(el.getAttribute("data-pct") || "0");
            const clamped = Math.max(0, Math.min(100, Number.isFinite(pct) ? pct : 0));
            requestAnimationFrame(function () {
                el.style.width = clamped + "%";
            });
        });
    }

    function initDiffColorizer() {
        document.querySelectorAll(".bm-diff-box").forEach(function (pre) {
            const raw = pre.textContent || "";
            if (!raw.trim() || pre.getAttribute("data-colorized") === "true") return;
            pre.setAttribute("data-colorized", "true");
            const lines = raw.split(/\r?\n/);
            pre.textContent = "";
            lines.forEach(function (line) {
                const span = document.createElement("span");
                span.className = "bm-diff-line";
                if (line.startsWith("+") && !line.startsWith("+++")) {
                    span.classList.add("bm-diff-add");
                } else if (line.startsWith("-") && !line.startsWith("---")) {
                    span.classList.add("bm-diff-del");
                } else if (line.startsWith("@@")) {
                    span.classList.add("bm-diff-hunk");
                }
                span.textContent = line;
                pre.appendChild(span);
            });
        });
    }

    function initSamples() {
        const textarea = document.getElementById("stackTrace");
        if (!textarea) return;
        document.querySelectorAll(".sample-trace-btn").forEach(function (btn) {
            btn.addEventListener("click", function () {
                const key = btn.getAttribute("data-sample");
                if (key && SAMPLE_TRACES[key]) {
                    textarea.value = SAMPLE_TRACES[key];
                    textarea.dispatchEvent(new Event("input"));
                    textarea.focus();
                }
            });
        });
        const clearBtn = document.getElementById("clear-trace-btn");
        if (clearBtn) {
            clearBtn.addEventListener("click", function () {
                textarea.value = "";
                textarea.dispatchEvent(new Event("input"));
                textarea.focus();
            });
        }
    }

    function initExplanationStreams() {
        document.querySelectorAll(".explain-stream-btn").forEach(function (btn) {
            btn.addEventListener("click", async function () {
                const bugId = Number(btn.getAttribute("data-bug-id"));
                const repository = btn.getAttribute("data-repository") || "";
                const targetId = btn.getAttribute("data-target-id");
                const stackInput = document.getElementById("stackTrace");
                const stackTrace = stackInput ? stackInput.value : "";
                const container = targetId ? document.getElementById(targetId) : null;
                if (!container || !bugId) return;

                const statusEl = container.querySelector(".explain-status");
                const contentEl = container.querySelector(".explain-content");

                btn.disabled = true;
                if (statusEl) statusEl.textContent = "Streaming verified diagnosis...";
                if (contentEl) {
                    contentEl.classList.add("bm-hidden");
                    contentEl.textContent = "";
                }

                try {
                    const headers = Object.assign({ "Content-Type": "application/json" }, getCsrfHeaders());
                    const response = await fetch("/api/explain/stream", {
                        method: "POST",
                        headers: headers,
                        body: JSON.stringify({
                            bugRecordId: bugId,
                            repository: repository || null,
                            stackTrace: stackTrace
                        })
                    });

                    if (!response.ok || !response.body) {
                        if (statusEl) statusEl.textContent = "Explanation unavailable (HTTP " + response.status + ").";
                        btn.disabled = false;
                        return;
                    }

                    const reader = response.body.getReader();
                    const decoder = new TextDecoder();
                    let buffer = "";
                    let currentEvent = "";

                    while (true) {
                        const part = await reader.read();
                        if (part.done) break;
                        buffer += decoder.decode(part.value, { stream: true });
                        const chunks = buffer.split("\n");
                        buffer = chunks.pop() || "";
                        for (const line of chunks) {
                            if (line.startsWith("event:")) {
                                currentEvent = line.slice(6).trim();
                            } else if (line.startsWith("data:")) {
                                const payloadRaw = line.slice(5).trim();
                                if (!payloadRaw) continue;
                                try {
                                    const payload = JSON.parse(payloadRaw);
                                    if (currentEvent === "progress" && statusEl) {
                                        statusEl.textContent = payload.message || "Working...";
                                    } else if (currentEvent === "result") {
                                        renderVerifiedExplanation(statusEl, contentEl, payload);
                                    }
                                } catch (_ignore) {
                                    // malformed chunk
                                }
                            }
                        }
                    }
                } catch (_err) {
                    if (statusEl) statusEl.textContent = "Stream interrupted — showing deterministic evidence only.";
                } finally {
                    btn.disabled = false;
                }
            });
        });
    }

    function renderVerifiedExplanation(statusEl, contentEl, payload) {
        if (!payload || !payload.verified || !payload.explanation) {
            if (statusEl) {
                statusEl.textContent = payload && payload.statusReason
                    ? "Verified gate: " + payload.statusReason + " (evidence only)."
                    : "AI explanation unavailable or rejected — showing verified evidence only.";
            }
            return;
        }
        if (statusEl) statusEl.textContent = "Verified against retrieved fix diff & commit history.";
        if (contentEl) {
            const exp = payload.explanation;
            const lines = [
                "Root Cause: " + (exp.rootCause || "See linked issue."),
                "Fix Summary: " + (exp.fixSummary || "See commit diff."),
                "Citations: [" + (Array.isArray(exp.citedChunkIds) ? exp.citedChunkIds.join(", ") : "") + "]",
                "Files: " + (Array.isArray(exp.citedFiles) ? exp.citedFiles.join(", ") : "n/a")
            ];
            if (exp.staleFixWarning) lines.push("Warning: " + exp.staleFixWarning);
            contentEl.textContent = lines.join("\n");
            contentEl.classList.remove("bm-hidden");
        }
    }

    function initExplorerFilter() {
        const searchInput = document.getElementById("explorer-search");
        const repoSelect = document.getElementById("explorer-repo-filter");
        const exSelect = document.getElementById("explorer-exception-filter");
        const clearBtn = document.getElementById("explorer-clear-btn");
        const rows = Array.from(document.querySelectorAll(".explorer-row"));
        if (!rows.length) return;

        if (exSelect) {
            const seen = new Set();
            rows.forEach(function (r) {
                const ex = r.getAttribute("data-exception");
                if (ex && !seen.has(ex)) {
                    seen.add(ex);
                    const opt = document.createElement("option");
                    opt.value = ex;
                    opt.textContent = ex;
                    exSelect.appendChild(opt);
                }
            });
        }

        function applyFilters() {
            const q = searchInput ? searchInput.value.trim().toLowerCase() : "";
            const repo = repoSelect ? repoSelect.value : "";
            const ex = exSelect ? exSelect.value : "";
            rows.forEach(function (row) {
                const rowRepo = row.getAttribute("data-repo") || "";
                const rowEx = row.getAttribute("data-exception") || "";
                const rowText = (row.getAttribute("data-search") || "").toLowerCase();
                const visible = (!repo || rowRepo === repo) && (!ex || rowEx === ex) && (!q || rowText.includes(q));
                row.classList.toggle("bm-hidden", !visible);
            });
        }

        [searchInput, repoSelect, exSelect].forEach(function (el) {
            if (el) {
                el.addEventListener("input", applyFilters);
                el.addEventListener("change", applyFilters);
            }
        });

        if (clearBtn) {
            clearBtn.addEventListener("click", function () {
                if (searchInput) searchInput.value = "";
                if (repoSelect) repoSelect.value = "";
                if (exSelect) exSelect.value = "";
                applyFilters();
            });
        }
    }

    function initSecurityLab() {
        const btn = document.getElementById("lab-preview-btn");
        const input = document.getElementById("lab-input");
        const outBox = document.getElementById("lab-output");
        const outText = document.getElementById("lab-output-text");
        if (!btn || !input || !outBox || !outText) return;

        btn.addEventListener("click", async function () {
            const raw = input.value.trim();
            if (!raw) return;
            btn.disabled = true;
            try {
                const resp = await fetch("/api/preview-parse", {
                    method: "POST",
                    headers: Object.assign({ "Content-Type": "application/json" }, getCsrfHeaders()),
                    body: JSON.stringify({ stackTrace: raw })
                });
                const data = await resp.json();
                outBox.classList.remove("bm-hidden");
                outText.textContent = JSON.stringify(data, null, 2);
            } catch (_err) {
                outBox.classList.remove("bm-hidden");
                outText.textContent = "Preview request failed.";
            } finally {
                btn.disabled = false;
            }
        });
    }

    document.addEventListener("DOMContentLoaded", function () {
        initTabs();
        initSidebar();
        initEditorEnhancements();
        initMatchSelection();
        initMeters();
        initDiffColorizer();
        initSamples();
        initExplanationStreams();
        initExplorerFilter();
        initSecurityLab();
    });
})();
