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
let waitingQueue = [];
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
/** @type {Map<string, number>} */
const demandByInterest = new Map();
/** @type {Map<string, number>} */
const ratings = new Map();

function loadState() {
  try {
    if (!fs.existsSync(DATA_FILE)) {
      return { bans: {}, strikes: {}, reports: [], queue: [], ratings: {} };
    }
    return JSON.parse(fs.readFileSync(DATA_FILE, "utf8"));
  } catch {
    return { bans: {}, strikes: {}, reports: [], queue: [], ratings: {} };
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
        ratings: Object.fromEntries(ratings.entries()),
      },
      null,
      2
    )
  );
}

const moderation = loadState();
if (moderation.ratings) {
  for (const [k, v] of Object.entries(moderation.ratings)) ratings.set(k, Number(v) || 0);
}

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

function onlineCount() {
  return io.engine.clientsCount || 0;
}

function presencePayload() {
  return {
    online: onlineCount(),
    waiting: waitingQueue.length,
    inCall: rooms.size * 2,
  };
}

function broadcastPresence() {
  io.emit("presence", presencePayload());
}

function trackDemand(interestedIn) {
  if (!interestedIn || interestedIn === "any") return;
  demandByInterest.set(interestedIn, (demandByInterest.get(interestedIn) || 0) + 1);
}

function almostMatchedFor(interest) {
  const key = interest && interest !== "any" ? interest : null;
  if (!key) {
    let top = null;
    let count = 0;
    for (const [k, v] of demandByInterest.entries()) {
      if (v > count) {
        top = k;
        count = v;
      }
    }
    if (!top || count <= 0) return null;
    return { interest: top, count };
  }
  return { interest: key, count: demandByInterest.get(key) || 0 };
}

app.get("/", (_req, res) => {
  res.json({
    name: "Blink signaling",
    status: "ok",
    ...presencePayload(),
    openModeration: moderation.queue.filter((q) => q.status === "open").length,
  });
});

app.get("/presence", (_req, res) => {
  res.json(presencePayload());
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
  const language =
    typeof data.language === "string" && data.language.trim()
      ? data.language.trim().toLowerCase()
      : "any";
  const userId =
    typeof data.userId === "string" && data.userId.trim() ? data.userId.trim() : null;
  const ageVerified = Boolean(data.ageVerified);
  const boost = Boolean(data.boost);
  return { gender, country, interestedIn, language, userId, ageVerified, boost };
}

function publicProfile(socketId) {
  const profile = profiles.get(socketId) || {};
  return {
    userId: profile.userId || null,
    gender: profile.gender || null,
    country: profile.country || null,
    language: profile.language || "any",
    rating: ratings.get(profile.userId) || 0,
  };
}

function preferencesCompatible(aId, bId) {
  const a = profiles.get(aId) || { gender: null, interestedIn: "any", language: "any" };
  const b = profiles.get(bId) || { gender: null, interestedIn: "any", language: "any" };
  const aOk = (a.interestedIn || "any") === "any" || a.interestedIn === b.gender;
  const bOk = (b.interestedIn || "any") === "any" || b.interestedIn === a.gender;
  const langOk =
    (a.language || "any") === "any" ||
    (b.language || "any") === "any" ||
    a.language === b.language;
  return aOk && bOk && langOk;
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
  broadcastPresence();
}

function removeFromQueue(socketId) {
  waitingQueue = waitingQueue.filter((id) => id !== socketId);
}

function enqueueWaiter(socketId, boost) {
  removeFromQueue(socketId);
  if (boost) waitingQueue.unshift(socketId);
  else waitingQueue.push(socketId);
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
      previewMs: 1600,
    });
    socket.emit("matched", {
      roomId,
      isOfferer: false,
      peerId,
      peer: publicProfile(peerId),
      previewMs: 1600,
    });
    broadcastPresence();
    return;
  }

  for (const id of deferred) waitingQueue.push(id);
  const me = profiles.get(socket.id) || {};
  enqueueWaiter(socket.id, Boolean(me.boost));
  trackDemand(me.interestedIn);
  socket.emit("waiting");
  socket.emit("almost-matched", almostMatchedFor(me.interestedIn));
  broadcastPresence();
  if (waitingQueue.length > 0) {
    io.emit("people-waiting", presencePayload());
  }
}

function peerSocketId(socketId) {
  const roomId = socketToRoom.get(socketId);
  const room = roomId && rooms.get(roomId);
  if (!room) return null;
  return room.a === socketId ? room.b : room.a;
}

io.on("connection", (socket) => {
  broadcastPresence();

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
      friends: Array.isArray(data.friends) ? data.friends : [],
    });
    socket.emit("registered", { userId, presence: presencePayload() });
    for (const friendId of data.friends || []) {
      const friendSock = userToSocket.get(friendId);
      if (friendSock) io.to(friendSock).emit("friend-online", { userId });
    }
    broadcastPresence();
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
      friends: profiles.get(socket.id)?.friends || [],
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
      friends: profiles.get(socket.id)?.friends || [],
    });
    tryMatch(socket);
  });

  socket.on("leave", () => {
    leaveRoom(socket.id);
    removeFromQueue(socket.id);
    broadcastPresence();
  });

  socket.on("instant-disconnect", () => {
    leaveRoom(socket.id);
    removeFromQueue(socket.id);
    socket.emit("disconnected-safe");
    broadcastPresence();
  });

  socket.on("rate-peer", (payload) => {
    const me = socketToUser.get(socket.id);
    const targetUserId = payload?.targetUserId;
    const liked = Boolean(payload?.liked);
    if (!me || !targetUserId) return;
    if (liked) {
      ratings.set(targetUserId, (ratings.get(targetUserId) || 0) + 1);
      saveState();
      const targetSock = userToSocket.get(targetUserId);
      if (targetSock) io.to(targetSock).emit("like-received", { fromUserId: me });
    }
    socket.emit("rate-ack", { targetUserId, liked });
  });

  socket.on("friend-request", (payload) => {
    const me = socketToUser.get(socket.id);
    const targetUserId = payload?.targetUserId;
    if (!me || !targetUserId) return;
    const targetSock = userToSocket.get(targetUserId);
    if (targetSock) {
      io.to(targetSock).emit("friend-request", { fromUserId: me });
    }
    socket.emit("friend-request-sent", { targetUserId });
  });

  socket.on("friend-accept", (payload) => {
    const me = socketToUser.get(socket.id);
    const fromUserId = payload?.fromUserId;
    if (!me || !fromUserId) return;
    const myProfile = profiles.get(socket.id) || {};
    myProfile.friends = [...new Set([...(myProfile.friends || []), fromUserId])];
    profiles.set(socket.id, myProfile);
    const fromSock = userToSocket.get(fromUserId);
    if (fromSock) {
      const fromProfile = profiles.get(fromSock) || {};
      fromProfile.friends = [...new Set([...(fromProfile.friends || []), me])];
      profiles.set(fromSock, fromProfile);
      io.to(fromSock).emit("friend-accepted", { userId: me });
    }
    socket.emit("friend-accepted", { userId: fromUserId });
  });

  socket.on("send-gift", (payload) => {
    const me = socketToUser.get(socket.id);
    const gift = payload?.gift || "Wave";
    const peerId = peerSocketId(socket.id);
    if (!me || !peerId) return;
    io.to(peerId).emit("gift-received", { fromUserId: me, gift });
    socket.emit("gift-sent", { gift });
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
    broadcastPresence();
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
      escalation:
        autoDetected || reason === "underage" || reason === "nudity"
          ? "human_review"
          : "standard",
      note: payload?.note || null,
    });

    const strikes = addStrike(targetUserId, reason);
    leaveRoom(socket.id);
    removeFromQueue(socket.id);
    socket.emit("report-ack", { id: entry.id, strikes });
    broadcastPresence();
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
    broadcastPresence();
  });
});

setInterval(broadcastPresence, 15000);

server.listen(PORT, "0.0.0.0", () => {
  console.log(`Blink signaling server on http://0.0.0.0:${PORT}`);
});
