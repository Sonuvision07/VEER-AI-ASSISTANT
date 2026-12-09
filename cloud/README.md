# VEER cloud (sync server)

A small Node.js server (no dependencies, Node 18+) that keeps one person's devices in step. It stores only encrypted items, times and device names.

```
cd cloud
node server.js add-device phone     # prints a token, shown once
node server.js add-device pc
PORT=8787 node server.js            # env: VEER_DATA (data folder), PORT, HOST
npm test
```

Put it behind HTTPS (Caddy, nginx, a tunnel) or reach it only through a private network (Tailscale). Do not expose plain http to the internet. Back up the `VEER_DATA` folder if you want the server's copy to survive. See `docs/SYNC.md` for the protocol.
