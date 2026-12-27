// crew-board: the live AI connection for When Do I Work. The phone sends its board here; an AI
// assistant reads it over MCP (streamable HTTP, stateless). Read-only for the AI.
//
//   POST   /crew-board/pair        phone key + {code}             registers the phone
//   PUT    /crew-board/board       phone key + {read_key, brief}  replaces the board
//   DELETE /crew-board/board       phone key                      wipes it and kills the AI link
//   POST   /crew-board/mcp/<key>   the AI link (or /mcp with Authorization: Bearer <key>)
//   GET    /crew-board/mcp/<key>   the same board as a plain page, for an AI that just opens links
//                                  (/text/<key> too)
//
// Deployed with "Verify JWT" off: every route checks its own key. Database: supabase/crew-board.sql.
const SB = (Deno.env.get("SUPABASE_URL") ?? "").replace(/\/+$/, "");
const SERVICE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const MAX_BODY = 24_000;
const VERSIONS = ["2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05"];
const HEADERS = { "Cache-Control": "no-store", "X-Robots-Tag": "noindex" };

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { ...HEADERS, "Content-Type": "application/json" } });
const fail = (status: number, error: string) => json({ error }, status);

async function sha256(s: string) {
  const d = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s));
  return [...new Uint8Array(d)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

async function db(path: string, init: RequestInit = {}) {
  const res = await fetch(`${SB}/rest/v1/${path}`, {
    ...init,
    headers: { apikey: SERVICE, Authorization: `Bearer ${SERVICE}`, "Content-Type": "application/json", Prefer: "return=representation", ...init.headers },
  });
  if (!res.ok) throw new Error(`database ${res.status}: ${(await res.text()).slice(0, 200)}`);
  const text = await res.text();
  return text ? JSON.parse(text) : null;
}

const validKey = (k: unknown): k is string => typeof k === "string" && /^[A-Za-z0-9_-]{32,100}$/.test(k);
const bearer = (req: Request) => (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");

// ---------- the phone ----------

async function phone(req: Request, route: string) {
  const key = bearer(req);
  if (!validKey(key)) return fail(401, "no phone key");
  const me = await sha256(key);

  if (req.method === "DELETE" && route === "board") {
    await db(`crew_boards?write_hash=eq.${me}`, { method: "PATCH", body: JSON.stringify({ brief: null, read_hash: null, updated_at: new Date().toISOString() }) });
    return json({ ok: true });
  }

  const raw = await req.text();
  if (raw.length > MAX_BODY) return fail(413, "too big");
  let body: Record<string, unknown>;
  try {
    body = JSON.parse(raw) ?? {};
  } catch {
    return fail(400, "bad JSON");
  }

  if (req.method === "POST" && route === "pair") {
    const ok = await db("rpc/crew_board_pair", {
      method: "POST",
      body: JSON.stringify({ p_code_hash: await sha256(String(body.code ?? "").trim().toUpperCase()), p_write_hash: me }),
    });
    return ok === true ? json({ ok: true }) : fail(403, "that pairing code isn't valid");
  }
  if (req.method === "PUT" && route === "board") {
    if (!validKey(body.read_key) || typeof body.brief !== "string" || body.brief.length > 20_000) return fail(400, "read_key and brief needed");
    const link = await sha256(body.read_key);
    // A new link hasn't been read by anyone yet.
    await db(`crew_boards?write_hash=eq.${me}&or=(read_hash.is.null,read_hash.neq.${link})`, { method: "PATCH", body: JSON.stringify({ last_read_at: null }) });
    const rows = await db(`crew_boards?write_hash=eq.${me}`, {
      method: "PATCH",
      body: JSON.stringify({ read_hash: link, brief: body.brief, updated_at: new Date().toISOString() }),
    });
    return rows?.length ? json({ ok: true, last_read: rows[0].last_read_at ? new Date(rows[0].last_read_at).toISOString() : null }) : fail(401, "this phone isn't paired");
  }
  return fail(405, "not allowed");
}

// ---------- the AI ----------

async function board(key: string, reading = false): Promise<string | null> {
  if (!validKey(key)) return null;
  const mine = `crew_boards?read_hash=eq.${await sha256(key)}`;
  const row = (await db(`${mine}&select=brief,updated_at`))?.[0];
  if (!row?.brief) return null;
  // Lets the phone show that the AI really is connected.
  if (reading) await db(mine, { method: "PATCH", body: JSON.stringify({ last_read_at: new Date().toISOString() }) }).catch(() => {});
  const min = Math.max(0, Math.round((Date.now() - Date.parse(row.updated_at)) / 60_000));
  const age = min < 60 ? `${min} min` : `${Math.floor(min / 60)} h ${min % 60} min`;
  return `The phone sent this ${age} ago. Railtime now = the "right now" time below + ${age}.` +
    (min >= 180 ? " This is old: the real board has probably moved, so say so in your answer." : "") + `\n\n${row.brief}`;
}

const TOOL = {
  name: "get_my_crew_board",
  title: "My crew board",
  description:
    "The user's railway crew board right now, read-only: their position, rest, who's ahead (positions only, no names), the pool's train lineup with call times, the board's rules, and their app's own estimate of which train they'll get. Call this whenever the user asks what or when they'll be working, when they might be called, or how much time they have. Fetch it fresh each time: it changes through the day.",
  inputSchema: { type: "object", properties: {}, additionalProperties: false },
  annotations: { readOnlyHint: true, destructiveHint: false, idempotentHint: true, openWorldHint: false },
};

type Rpc = { id?: string | number | null; method?: string; params?: Record<string, unknown> };

async function rpc(m: Rpc, key: string) {
  const ok = (result: unknown) => ({ jsonrpc: "2.0", id: m.id, result });
  const err = (code: number, message: string) => ({ jsonrpc: "2.0", id: m.id ?? null, error: { code, message } });
  if (typeof m?.method !== "string") return err(-32600, "Invalid request");
  if (m.id === undefined) return null; // a notification
  switch (m.method) {
    case "initialize": {
      const asked = String(m.params?.protocolVersion ?? "");
      return ok({
        protocolVersion: VERSIONS.includes(asked) ? asked : VERSIONS[1],
        capabilities: { tools: {} },
        serverInfo: { name: "when-do-i-work", title: "When Do I Work", version: "1.0.0" },
        instructions: "The user's live railway crew board. Use get_my_crew_board to work out which train they'll be called for and when.",
      });
    }
    case "ping":
      return ok({});
    case "tools/list":
      return ok({ tools: [TOOL] });
    case "tools/call": {
      if (m.params?.name !== TOOL.name) return err(-32602, "Unknown tool");
      const text = await board(key, true);
      return ok(text ? { content: [{ type: "text", text }] } : { isError: true, content: [{ type: "text", text: "The connection was just turned off on the phone." }] });
    }
    default:
      return err(-32601, "Method not found");
  }
}

async function page(req: Request, key: string) {
  const text = await board(key, req.method === "GET");
  return text
    ? new Response(req.method === "HEAD" ? null : text, { headers: { ...HEADERS, "Content-Type": "text/plain; charset=utf-8" } })
    : fail(404, "This link is off or was replaced. Copy a new one from When Do I Work → Settings.");
}

async function mcp(req: Request, key: string) {
  // An MCP client asking for an event stream gets 405 (there isn't one); anything else is opening the link.
  const stream = (req.headers.get("Accept") ?? "").includes("text/event-stream");
  if (key && !stream && (req.method === "GET" || req.method === "HEAD")) return await page(req, key);
  if (req.method !== "POST") return new Response(null, { status: 405, headers: { ...HEADERS, Allow: "POST" } });
  if ((await board(key)) === null) return fail(key ? 404 : 401, "This link is off or was replaced. Copy a new one from When Do I Work → Settings.");
  const raw = await req.text();
  if (raw.length > MAX_BODY) return fail(413, "too big");
  let msg: Rpc | Rpc[];
  try {
    msg = JSON.parse(raw);
  } catch {
    return json({ jsonrpc: "2.0", id: null, error: { code: -32700, message: "Parse error" } }, 400);
  }
  if (Array.isArray(msg)) {
    if (msg.length > 20) return fail(413, "too many messages");
    const out = (await Promise.all(msg.map((m) => rpc(m, key)))).filter(Boolean);
    return out.length ? json(out) : new Response(null, { status: 202, headers: HEADERS });
  }
  const out = await rpc(msg, key);
  return out ? json(out) : new Response(null, { status: 202, headers: HEADERS });
}

Deno.serve(async (req: Request) => {
  try {
    const parts = new URL(req.url).pathname.split("/").filter(Boolean);
    const [route = "", key = ""] = parts.slice(parts.indexOf("crew-board") + 1);
    if (route === "pair" || route === "board") return await phone(req, route);
    if (route === "mcp") return await mcp(req, key || bearer(req));
    if (route === "text" && (req.method === "GET" || req.method === "HEAD")) return await page(req, key);
    return fail(404, "not found");
  } catch (e) {
    console.error(e instanceof Error ? e.message : e);
    return fail(500, "server error");
  }
});
