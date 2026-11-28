const express = require("express");
const http = require("http");
const { Server } = require("socket.io");
const { v4: uuidv4 } = require("uuid");
const cors = require("cors");

const PORT = process.env.PORT || 3000;
const MIN_CALL_MS = 5000;

const app = express();
app.use(cors());
app.get("/", (_req, res) => {
  res.json({
    name: "Blink signaling",
    status: "ok",
    waiting: waitingQueue.length,
    rooms: rooms.size,
  });
});

const server = http.createServer(app);
const io = new Server(server, {
  cors: { origin: "*", methods: ["GET", "POST"] },
  transports: ["websocket", "polling"],
});

/** @type {string[]} */
const waitingQueue = [];
/** @type {Map<string, { a: string, b: string, matchedAt: number }>} */
const rooms = new Map();
/** @type {Map<string, string>} */
const socketToRoom = new Map();
/** @type {Map<string, { gender: string|null, country: string|null, interestedIn: string }>} */
const profiles = new Map();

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
  return { gender, country, interestedIn };
}

function publicProfile(socketId) {
  const profile = profiles.get(socketId) || {
    gender: null,
    country: null,
    interestedIn: "any",
  };
  return {
    gender: profile.gender,
    country: profile.country,
  };
}

function preferencesCompatible(aId, bId) {
  const a = profiles.get(aId) || { gender: null, interestedIn: "any" };
  const b = profiles.get(bId) || { gender: null, interestedIn: "any" };
  const aWants = a.interestedIn || "any";
  const bWants = b.interestedIn || "any";
  const aOk = aWants === "any" || aWants === b.gender;
  const bOk = bWants === "any" || bWants === a.gender;
  return aOk && bOk;
}

function remainingLockMs(socketId) {
  const roomId = socketToRoom.get(socketId);
  if (!roomId) return 0;
  const room = rooms.get(roomId);
  if (!room) return 0;
  const elapsed = Date.now() - room.matchedAt;
  return Math.max(0, MIN_CALL_MS - elapsed);
}

function leaveRoom(socketId, { force = false } = {}) {
  const waitMs = remainingLockMs(socketId);
  if (!force && waitMs > 0) {
    return { blocked: true, waitMs };
  }
  const roomId = socketToRoom.get(socketId);
  if (!roomId) return { blocked: false, waitMs: 0 };
  const room = rooms.get(roomId);
  socketToRoom.delete(socketId);
  if (!room) return { blocked: false, waitMs: 0 };

  const peerId = room.a === socketId ? room.b : room.a;
  rooms.delete(roomId);
  if (peerId) {
    socketToRoom.delete(peerId);
    io.to(peerId).emit("peer-left");
  }
  return { blocked: false, waitMs: 0 };
}

function removeFromQueue(socketId) {
  const idx = waitingQueue.indexOf(socketId);
  if (idx >= 0) waitingQueue.splice(idx, 1);
}

function tryMatch(socket) {
  removeFromQueue(socket.id);
  leaveRoom(socket.id, { force: true });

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

    const roomId = uuidv4();
    const matchedAt = Date.now();
    rooms.set(roomId, { a: socket.id, b: peerId, matchedAt });
    socketToRoom.set(socket.id, roomId);
    socketToRoom.set(peerId, roomId);

    // Put skipped peers back at the front, preserving order
    for (let i = deferred.length - 1; i >= 0; i--) {
      waitingQueue.unshift(deferred[i]);
    }

    peerSocket.emit("matched", {
      roomId,
      isOfferer: true,
      peerId: socket.id,
      peer: publicProfile(socket.id),
      minCallMs: MIN_CALL_MS,
    });
    socket.emit("matched", {
      roomId,
      isOfferer: false,
      peerId,
      peer: publicProfile(peerId),
      minCallMs: MIN_CALL_MS,
    });
    console.log(
      `Matched ${peerId} <-> ${socket.id} in ${roomId}`,
      profiles.get(peerId),
      profiles.get(socket.id)
    );
    return;
  }

  for (const id of deferred) waitingQueue.push(id);
  waitingQueue.push(socket.id);
  socket.emit("waiting");
  console.log(`Waiting: ${socket.id} (queue=${waitingQueue.length})`);
}

io.on("connection", (socket) => {
  console.log(`Connected: ${socket.id}`);

  socket.on("find-match", (payload) => {
    profiles.set(socket.id, normalizeProfile(payload));
    tryMatch(socket);
  });

  socket.on("next", (payload) => {
    const result = leaveRoom(socket.id);
    if (result.blocked) {
      socket.emit("leave-blocked", { waitMs: result.waitMs });
      return;
    }
    profiles.set(socket.id, normalizeProfile(payload));
    tryMatch(socket);
  });

  socket.on("leave", () => {
    const result = leaveRoom(socket.id);
    if (result.blocked) {
      socket.emit("leave-blocked", { waitMs: result.waitMs });
      return;
    }
    removeFromQueue(socket.id);
  });

  socket.on("offer", (payload) => {
    const roomId = socketToRoom.get(socket.id);
    const room = roomId && rooms.get(roomId);
    if (!room) return;
    const peerId = room.a === socket.id ? room.b : room.a;
    io.to(peerId).emit("offer", payload);
  });

  socket.on("answer", (payload) => {
    const roomId = socketToRoom.get(socket.id);
    const room = roomId && rooms.get(roomId);
    if (!room) return;
    const peerId = room.a === socket.id ? room.b : room.a;
    io.to(peerId).emit("answer", payload);
  });

  socket.on("ice-candidate", (payload) => {
    const roomId = socketToRoom.get(socket.id);
    const room = roomId && rooms.get(roomId);
    if (!room) return;
    const peerId = room.a === socket.id ? room.b : room.a;
    io.to(peerId).emit("ice-candidate", payload);
  });

  socket.on("disconnect", () => {
    console.log(`Disconnected: ${socket.id}`);
    // Hard disconnect still ends the room (app kill / network drop)
    leaveRoom(socket.id, { force: true });
    removeFromQueue(socket.id);
    profiles.delete(socket.id);
  });
});

server.listen(PORT, "0.0.0.0", () => {
  console.log(`Blink signaling server on http://0.0.0.0:${PORT}`);
});
