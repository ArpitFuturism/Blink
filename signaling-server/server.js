const express = require("express");
const http = require("http");
const { Server } = require("socket.io");
const { v4: uuidv4 } = require("uuid");
const cors = require("cors");
const fs = require("fs");
const path = require("path");

const PORT = process.env.PORT || 3000;
const STRIKE_BAN_THRESHOLD = 3;
const BAN_MS = 7 * 24 * 60 * 60 * 1000;
const DATA_FILE = path.join(__dirname, "moderation-data.json");

const app = express();
app.use(cors());
app.use(express.json({ limit: "256kb" }));

/** @type {string[]} */
const waitingQueue = [];
/** @type {Map<string, { a: string, b: string, matchedAt: number }>} */
const rooms = new Map();
/** @type {Map<string, string>} */
const socketToRoom = new Map();
/** @type {Map<string, any>} */
const profiles = new Map();
/** @type {Map<string, string>} */
const socketToUser = new Map();
/** @type {Map<string, string>} */
const userToSocket = new Map();

function loadState() {
  try {
    if (!fs.existsSync(DATA_FILE)) {
      return { bans: {}, strikes: {}, reports: [], queue: [] };
    }
    return JSON.parse(fs.readFileSync(DATA_FILE, "utf8"));
  } catch {
    return { bans: {}, strikes: {}, reports: [], queue: [] };
  }
}

function saveState() {
  fs.writeFileSync(
    DATA_FILE,
    JSON.stringify(
      {
        bans: moderation.bans,
        strikes: moderation.strikes,
        reports: moderation.reports.slice(-500),
        queue: moderation.queue.slice(-500),
      },
      null,
      2
    )
  );
}

const moderation = loadState();

function isBanned(userId) {
  const ban = moderation.bans[userId];
  if (!ban) return false;
  if (ban.until && Date.now() > ban.until) {
    delete moderation.bans[userId];
    saveState();
    return false;
  }
  return true;
}

function banUser(userId, reason, escalated = false) {
  moderation.bans[userId] = {
    reason,
    until: Date.now() + BAN_MS,
    escalated,
    at: Date.now(),
  };
  saveState();
  const sockId = userToSocket.get(userId);
  if (sockId) {
    io.to(sockId).emit("banned", {
      reason,
      until: moderation.bans[userId].until,
      escalated,
    });
    const sock = io.sockets.sockets.get(sockId);
    if (sock) sock.disconnect(true);
  }
}

function enqueueModeration(item) {
  const entry = {
    id: uuidv4(),
    status: "open",
    escalation: item.escalation || "standard",
    createdAt: Date.now(),
    ...item,
  };
  moderation.queue.unshift(entry);
  moderation.reports.unshift(entry);
  saveState();
  return entry;
}

function addStrike(userId, reason) {
  const current = moderation.strikes[userId] || 0;
  const next = current + 1;
  moderation.strikes[userId] = next;
  saveState();
  if (next >= STRIKE_BAN_THRESHOLD) {
    banUser(userId, `Repeat offender (${next} strikes): ${reason}`, true);
    enqueueModeration({
      type: "auto_ban",
      targetUserId: userId,
      reason,
      strikes: next,
      escalation: "human_review",
      note: "Automatic ban after repeated offenses. Awaiting human moderator review.",
    });
  }
  return next;
}

app.get("/", (_req, res) => {
  res.json({
    name: "Blink signaling",
    status: "ok",
    waiting: waitingQueue.length,
    rooms: rooms.size,
    openModeration: moderation.queue.filter((q) => q.status === "open").length,
  });
});

app.get("/moderation/queue", (_req, res) => {
  res.json({
    open: moderation.queue.filter((q) => q.status === "open"),
    bans: moderation.bans,
    strikes: moderation.strikes,
  });
});

app.post("/moderation/:id/escalate", (req, res) => {
  const item = moderation.queue.find((q) => q.id === req.params.id);
  if (!item) return res.status(404).json({ error: "not_found" });
  item.escalation = "human_review";
  item.status = "escalated";
  item.escalatedAt = Date.now();
  item.note = req.body?.note || item.note || "Escalated for human moderation";
  saveState();
  res.json(item);
});

app.post("/moderation/:id/resolve", (req, res) => {
  const item = moderation.queue.find((q) => q.id === req.params.id);
  if (!item) return res.status(404).json({ error: "not_found" });
  item.status = "resolved";
  item.resolvedAt = Date.now();
  item.resolution = req.body?.resolution || "resolved";
  if (req.body?.banTarget && item.targetUserId) {
    banUser(item.targetUserId, req.body.resolution || "Moderator ban", true);
  }
  saveState();
  res.json(item);
});

const server = http.createServer(app);
const io = new Server(server, {
  cors: { origin: "*", methods: ["GET", "POST"] },
  transports: ["websocket", "polling"],
});

function normalizeProfile(payload) {
  const data = payload && typeof payload === "object" ? payload : {};
  const gender =
    typeof data.gender === "string" && data.gender.trim()
      ? data.gender.trim().toLowerCase()
      : null;
  const country =
    typeof data.country === "string" && data.country.trim()
      ? data.country.trim()
      : null;
  const interestedIn =
    typeof data.interestedIn === "string" && data.interestedIn.trim()
      ? data.interestedIn.trim().toLowerCase()
      : "any";
  const userId =
    typeof data.userId === "string" && data.userId.trim() ? data.userId.trim() : null;
  const ageVerified = Boolean(data.ageVerified);
  return { gender, country, interestedIn, userId, ageVerified };
}

function publicProfile(socketId) {
  const profile = profiles.get(socketId) || {};
  return {
    userId: profile.userId || null,
    gender: profile.gender || null,
    country: profile.country || null,
  };
}

function preferencesCompatible(aId, bId) {
  const a = profiles.get(aId) || { gender: null, interestedIn: "any" };
  const b = profiles.get(bId) || { gender: null, interestedIn: "any" };
  const aOk = (a.interestedIn || "any") === "any" || a.interestedIn === b.gender;
  const bOk = (b.interestedIn || "any") === "any" || b.interestedIn === a.gender;
  return aOk && bOk;
}

function leaveRoom(socketId) {
  const roomId = socketToRoom.get(socketId);
  if (!roomId) return;
  const room = rooms.get(roomId);
  socketToRoom.delete(socketId);
  if (!room) return;
  const peerId = room.a === socketId ? room.b : room.a;
  rooms.delete(roomId);
  if (peerId) {
    socketToRoom.delete(peerId);
    io.to(peerId).emit("peer-left");
  }
}

function removeFromQueue(socketId) {
  const idx = waitingQueue.indexOf(socketId);
  if (idx >= 0) waitingQueue.splice(idx, 1);
}

function tryMatch(socket) {
  removeFromQueue(socket.id);
  leaveRoom(socket.id);

  const deferred = [];
  while (waitingQueue.length > 0) {
    const peerId = waitingQueue.shift();
    if (!peerId || peerId === socket.id) continue;
    const peerSocket = io.sockets.sockets.get(peerId);
    if (!peerSocket || !peerSocket.connected) continue;
    if (!preferencesCompatible(socket.id, peerId)) {
      deferred.push(peerId);
      continue;
    }

    const me = profiles.get(socket.id) || {};
    const peer = profiles.get(peerId) || {};
    if (me.userId && peer.userId && me.blocked?.includes(peer.userId)) {
      deferred.push(peerId);
      continue;
    }
    if (peer.userId && me.userId && peer.blocked?.includes(me.userId)) {
      deferred.push(peerId);
      continue;
    }

    const roomId = uuidv4();
    rooms.set(roomId, { a: socket.id, b: peerId, matchedAt: Date.now() });
    socketToRoom.set(socket.id, roomId);
    socketToRoom.set(peerId, roomId);

    for (let i = deferred.length - 1; i >= 0; i--) waitingQueue.unshift(deferred[i]);

    peerSocket.emit("matched", {
      roomId,
      isOfferer: true,
      peerId: socket.id,
      peer: publicProfile(socket.id),
    });
    socket.emit("matched", {
      roomId,
      isOfferer: false,
      peerId,
      peer: publicProfile(peerId),
    });
    return;
  }

  for (const id of deferred) waitingQueue.push(id);
  waitingQueue.push(socket.id);
  socket.emit("waiting");
}

function peerSocketId(socketId) {
  const roomId = socketToRoom.get(socketId);
  const room = roomId && rooms.get(roomId);
  if (!room) return null;
  return room.a === socketId ? room.b : room.a;
}

io.on("connection", (socket) => {
  console.log(`Connected: ${socket.id}`);

  socket.on("register", (payload) => {
    const data = payload && typeof payload === "object" ? payload : {};
    const userId = typeof data.userId === "string" ? data.userId.trim() : null;
    if (!userId) {
      socket.emit("error-message", { message: "Missing user id" });
      return;
    }
    if (isBanned(userId)) {
      socket.emit("banned", moderation.bans[userId]);
      socket.disconnect(true);
      return;
    }
    if (!data.ageVerified) {
      socket.emit("error-message", { message: "Age assurance required (18+)." });
      socket.disconnect(true);
      return;
    }
    socketToUser.set(socket.id, userId);
    userToSocket.set(userId, socket.id);
    profiles.set(socket.id, {
      ...(profiles.get(socket.id) || {}),
      userId,
      ageVerified: true,
      blocked: Array.isArray(data.blocked) ? data.blocked : [],
    });
    socket.emit("registered", { userId });
  });

  socket.on("find-match", (payload) => {
    const userId = socketToUser.get(socket.id);
    if (!userId || isBanned(userId)) {
      socket.emit("banned", moderation.bans[userId] || { reason: "Not allowed" });
      return;
    }
    const profile = normalizeProfile(payload);
    profiles.set(socket.id, {
      ...(profiles.get(socket.id) || {}),
      ...profile,
      userId,
      blocked: profiles.get(socket.id)?.blocked || [],
    });
    tryMatch(socket);
  });

  socket.on("next", (payload) => {
    leaveRoom(socket.id);
    const userId = socketToUser.get(socket.id);
    const profile = normalizeProfile(payload);
    profiles.set(socket.id, {
      ...(profiles.get(socket.id) || {}),
      ...profile,
      userId,
      blocked: profiles.get(socket.id)?.blocked || [],
    });
    tryMatch(socket);
  });

  socket.on("leave", () => {
    leaveRoom(socket.id);
    removeFromQueue(socket.id);
  });

  socket.on("instant-disconnect", () => {
    leaveRoom(socket.id);
    removeFromQueue(socket.id);
    socket.emit("disconnected-safe");
  });

  socket.on("block-user", (payload) => {
    const me = socketToUser.get(socket.id);
    const targetUserId = payload?.targetUserId;
    if (!me || !targetUserId) return;
    const profile = profiles.get(socket.id) || {};
    const blocked = new Set(profile.blocked || []);
    blocked.add(targetUserId);
    profile.blocked = [...blocked];
    profiles.set(socket.id, profile);
    leaveRoom(socket.id);
    removeFromQueue(socket.id);
    enqueueModeration({
      type: "block",
      reporterUserId: me,
      targetUserId,
      reason: "block",
      escalation: "standard",
    });
    socket.emit("block-ack", { targetUserId });
  });

  socket.on("report-user", (payload) => {
    const me = socketToUser.get(socket.id);
    const targetUserId = payload?.targetUserId;
    const reason = payload?.reason || "other";
    const autoDetected = Boolean(payload?.autoDetected);
    if (!me || !targetUserId) return;

    const entry = enqueueModeration({
      type: "report",
      reporterUserId: me,
      targetUserId,
      reason,
      autoDetected,
      confidence: payload?.confidence || null,
      escalation: autoDetected || reason === "underage" || reason === "nudity"
        ? "human_review"
        : "standard",
      note: payload?.note || null,
    });

    const strikes = addStrike(targetUserId, reason);
    leaveRoom(socket.id);
    removeFromQueue(socket.id);
    socket.emit("report-ack", { id: entry.id, strikes });
  });

  socket.on("safety-alert", (payload) => {
    const me = socketToUser.get(socket.id);
    if (!me) return;
    const type = payload?.type || "unknown";
    const confidence = Number(payload?.confidence || 0);
    enqueueModeration({
      type: "safety_alert",
      reporterUserId: me,
      targetUserId: me,
      reason: type,
      autoDetected: true,
      confidence,
      escalation: confidence >= 0.5 ? "human_review" : "standard",
      note: "AI-assisted on-device safety alert",
    });
    if (type === "nudity" && confidence >= 0.5) {
      addStrike(me, "ai_nudity");
      leaveRoom(socket.id);
      removeFromQueue(socket.id);
      socket.emit("safety-action", {
        action: "disconnect",
        message: "Possible explicit content detected. Call ended and sent for review.",
      });
    }
    if (type === "harassment" && confidence >= 0.6) {
      enqueueModeration({
        type: "harassment_signal",
        reporterUserId: me,
        targetUserId: me,
        reason: "harassment",
        autoDetected: true,
        confidence,
        escalation: "human_review",
      });
    }
  });

  socket.on("offer", (payload) => {
    const peerId = peerSocketId(socket.id);
    if (peerId) io.to(peerId).emit("offer", payload);
  });
  socket.on("answer", (payload) => {
    const peerId = peerSocketId(socket.id);
    if (peerId) io.to(peerId).emit("answer", payload);
  });
  socket.on("ice-candidate", (payload) => {
    const peerId = peerSocketId(socket.id);
    if (peerId) io.to(peerId).emit("ice-candidate", payload);
  });

  socket.on("disconnect", () => {
    const userId = socketToUser.get(socket.id);
    leaveRoom(socket.id);
    removeFromQueue(socket.id);
    profiles.delete(socket.id);
    socketToUser.delete(socket.id);
    if (userId && userToSocket.get(userId) === socket.id) {
      userToSocket.delete(userId);
    }
  });
});

server.listen(PORT, "0.0.0.0", () => {
  console.log(`Blink signaling server on http://0.0.0.0:${PORT}`);
});
