const express = require("express");
const http = require("http");
const { Server } = require("socket.io");
const { v4: uuidv4 } = require("uuid");
const cors = require("cors");

const PORT = process.env.PORT || 3000;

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
/** @type {Map<string, { a: string, b: string }>} */
const rooms = new Map();
/** @type {Map<string, string>} */
const socketToRoom = new Map();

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

  while (waitingQueue.length > 0) {
    const peerId = waitingQueue.shift();
    if (!peerId || peerId === socket.id) continue;
    const peerSocket = io.sockets.sockets.get(peerId);
    if (!peerSocket || !peerSocket.connected) continue;

    const roomId = uuidv4();
    rooms.set(roomId, { a: socket.id, b: peerId });
    socketToRoom.set(socket.id, roomId);
    socketToRoom.set(peerId, roomId);

    // First in pair creates the offer
    peerSocket.emit("matched", { roomId, isOfferer: true, peerId: socket.id });
    socket.emit("matched", { roomId, isOfferer: false, peerId });
    console.log(`Matched ${peerId} <-> ${socket.id} in ${roomId}`);
    return;
  }

  waitingQueue.push(socket.id);
  socket.emit("waiting");
  console.log(`Waiting: ${socket.id} (queue=${waitingQueue.length})`);
}

io.on("connection", (socket) => {
  console.log(`Connected: ${socket.id}`);

  socket.on("find-match", () => tryMatch(socket));

  socket.on("next", () => {
    leaveRoom(socket.id);
    tryMatch(socket);
  });

  socket.on("leave", () => {
    leaveRoom(socket.id);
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
    leaveRoom(socket.id);
    removeFromQueue(socket.id);
  });
});

server.listen(PORT, "0.0.0.0", () => {
  console.log(`Blink signaling server on http://0.0.0.0:${PORT}`);
});
