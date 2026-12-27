#!/usr/bin/env node
/**
 * Zero-dependency Node 18+ stdio MCP bridge for Daywatch Android.
 * Connects over local Wi-Fi to the read-only HTTPS server exposed by the Daywatch Android app.
 * The phone uses its own certificate, so it is recognized by the SHA-256 fingerprint shown in the app.
 *
 * Usage:
 *   node daywatch-mcp-bridge.mjs --url https://192.168.x.x:38472 --token YOUR_PASSCODE --fingerprint SHA256
 */

import http from "node:http";
import readline from "node:readline";
import tls from "node:tls";

const TIMEOUT_MS = 15_000;

function parseArgs(argv) {
  const args = {
    url: process.env.DAYWATCH_URL || "",
    token: process.env.DAYWATCH_TOKEN || "",
    fingerprint: process.env.DAYWATCH_FINGERPRINT || ""
  };
  for (let i = 2; i < argv.length; i++) {
    if (argv[i] === "--url" && argv[i + 1]) args.url = argv[++i];
    else if (argv[i] === "--token" && argv[i + 1]) args.token = argv[++i];
    else if (argv[i] === "--fingerprint" && argv[i + 1]) args.fingerprint = argv[++i];
  }
  return args;
}

function fail(message) {
  process.stderr.write(`${message}\n`);
  process.exit(1);
}

const hexOnly = (text) => text.replace(/[^0-9a-f]/gi, "").toLowerCase();

const { url, token, fingerprint } = parseArgs(process.argv);
if (!url || !token || !fingerprint) {
  fail("Usage: node daywatch-mcp-bridge.mjs --url https://<phone-ip>:38472 --token <passcode> --fingerprint <sha256>");
}
if (!URL.canParse(url) || new URL(url).protocol !== "https:") fail("The Daywatch URL must start with https://");
if (hexOnly(fingerprint).length !== 64) fail("The fingerprint must be the 64 hex digits shown in the Daywatch app");
const phone = new URL(url);

const TOOLS = [
  {
    name: "search",
    description: "Search Daywatch recorded conversations by keyword (read-only).",
    inputSchema: {
      type: "object",
      properties: { query: { type: "string", description: "Keyword or phrase to search" } },
      required: ["query"]
    }
  },
  {
    name: "read_transcript",
    description: "Read the timestamped transcript sentences for a conversationId.",
    inputSchema: {
      type: "object",
      properties: { conversationId: { type: "string" } },
      required: ["conversationId"]
    }
  },
  {
    name: "read_note",
    description: "Read a structured note summary, key points, and todos by note id or conversationId.",
    inputSchema: {
      type: "object",
      properties: { id: { type: "string" } },
      required: ["id"]
    }
  },
  {
    name: "list_todos",
    description: "List open todos from all notes (read-only). Set includeCompleted to also list finished ones.",
    inputSchema: {
      type: "object",
      properties: { includeCompleted: { type: "boolean" } }
    }
  },
  {
    name: "daily_summary",
    description: "Read conversations and total duration for a day (YYYY-MM-DD).",
    inputSchema: {
      type: "object",
      properties: { day: { type: "string", description: "YYYY-MM-DD" } }
    }
  }
];

function send(msg) {
  process.stdout.write(JSON.stringify(msg) + "\n");
}

/** Opens a TLS connection and only hands it over when the certificate is the phone's. */
function connectToPhone() {
  return new Promise((resolve, reject) => {
    const socket = tls.connect({
      host: phone.hostname,
      port: Number(phone.port || 443),
      minVersion: "TLSv1.2",
      // No authority signs the phone's certificate; the fingerprint below replaces that check
      rejectUnauthorized: false
    });
    socket.setTimeout(TIMEOUT_MS, () => socket.destroy(new Error("The phone did not answer in time")));
    socket.once("error", reject);
    socket.once("secureConnect", () => {
      const actual = hexOnly(socket.getPeerCertificate().fingerprint256 || "");
      if (actual === hexOnly(fingerprint)) {
        resolve(socket);
      } else {
        socket.destroy();
        reject(new Error("The certificate fingerprint does not match the phone. The passcode was not sent."));
      }
    });
  });
}

async function callPhoneTool(name, args) {
  const socket = await connectToPhone();
  const body = JSON.stringify({ name, arguments: args || {} });
  return new Promise((resolve, reject) => {
    const req = http.request({
      createConnection: () => socket,
      host: phone.hostname,
      method: "POST",
      path: "/mcp/tool",
      headers: {
        "Content-Type": "application/json",
        "Content-Length": Buffer.byteLength(body),
        Authorization: `Bearer ${token}`
      }
    });
    req.once("error", reject);
    req.once("response", (res) => {
      const chunks = [];
      res.on("data", (chunk) => chunks.push(chunk));
      res.once("error", reject);
      res.once("end", () => {
        const text = Buffer.concat(chunks).toString("utf8");
        if (res.statusCode === 200) resolve(text);
        else reject(new Error(`Daywatch Phone HTTP ${res.statusCode}: ${text}`));
      });
    });
    req.end(body);
  });
}

const rl = readline.createInterface({ input: process.stdin, crlfDelay: Infinity });
rl.on("line", async (line) => {
  const trimmed = line.trim();
  if (!trimmed) return;
  let req;
  try {
    req = JSON.parse(trimmed);
  } catch {
    return;
  }

  const { id, method, params } = req;
  if (id === undefined) return; // notification

  try {
    if (method === "initialize") {
      send({
        jsonrpc: "2.0",
        id,
        result: {
          protocolVersion: "2024-11-05",
          capabilities: { tools: {} },
          serverInfo: { name: "daywatch-android-bridge", version: "1.0.0" }
        }
      });
    } else if (method === "ping") {
      send({ jsonrpc: "2.0", id, result: {} });
    } else if (method === "tools/list") {
      send({ jsonrpc: "2.0", id, result: { tools: TOOLS } });
    } else if (method === "tools/call") {
      const toolName = params?.name;
      const toolArgs = params?.arguments || {};
      const resultText = await callPhoneTool(toolName, toolArgs);
      send({
        jsonrpc: "2.0",
        id,
        result: {
          content: [{ type: "text", text: resultText }]
        }
      });
    } else {
      send({
        jsonrpc: "2.0",
        id,
        error: { code: -32601, message: `Method not found: ${method}` }
      });
    }
  } catch (err) {
    send({
      jsonrpc: "2.0",
      id,
      result: {
        isError: true,
        content: [{ type: "text", text: String(err?.message || err) }]
      }
    });
  }
});
