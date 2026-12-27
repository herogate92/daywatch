#!/usr/bin/env node
/**
 * Zero-dependency Node 18+ stdio MCP bridge for Daywatch Android.
 * Connects over local Wi-Fi to the read-only HTTP server exposed by the Daywatch Android app.
 *
 * Usage:
 *   node daywatch-mcp-bridge.mjs --url http://192.168.x.x:38472 --token YOUR_PASSCODE
 */

import readline from "node:readline";

function parseArgs(argv) {
  const args = { url: process.env.DAYWATCH_URL || "", token: process.env.DAYWATCH_TOKEN || "" };
  for (let i = 2; i < argv.length; i++) {
    if (argv[i] === "--url" && argv[i + 1]) args.url = argv[++i];
    else if (argv[i] === "--token" && argv[i + 1]) args.token = argv[++i];
  }
  return args;
}

const { url, token } = parseArgs(process.argv);
if (!url || !token) {
  process.stderr.write("Usage: node daywatch-mcp-bridge.mjs --url http://<phone-ip>:38472 --token <passcode>\n");
  process.exit(1);
}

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
    description: "Read a structured note summary, key points, and todos by note id.",
    inputSchema: {
      type: "object",
      properties: { id: { type: "string" } },
      required: ["id"]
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

async function callPhoneTool(name, args) {
  const res = await fetch(`${url.replace(/\/$/, "")}/mcp/tool`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${token}`
    },
    body: JSON.stringify({ name, arguments: args || {} })
  });
  const text = await res.text();
  if (!res.ok) {
    throw new Error(`Daywatch Phone HTTP ${res.status}: ${text}`);
  }
  return text;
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
