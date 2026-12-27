package com.bishalaryal.nodepocket

/** Bundled Express website template, written when the user creates the project. */
object Template {
    const val PACKAGE_JSON = """{
  "name": "my-express-website",
  "version": "1.0.0",
  "description": "My first Node.js website, made with NodePocket",
  "main": "server.js",
  "scripts": {
    "start": "node server.js"
  },
  "dependencies": {
    "express": "^4.21.2"
  }
}
"""

    const val SERVER_JS = """const express = require('express');
const path = require('path');

const app = express();
const PORT = process.env.PORT || 3000;
const HOST = process.env.HOST || '127.0.0.1';

app.use(express.static(path.join(__dirname, 'public')));

app.get('/api/hello', (req, res) => {
  res.json({ message: 'Hello from Node.js on your phone!' });
});

app.listen(PORT, HOST, () => {
  console.log('Server running at http://' + HOST + ':' + PORT + '/');
});
"""

    const val INDEX_HTML = """<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>My Express Website</title>
  <style>
    body { font-family: system-ui, sans-serif; background: #ffffff; color: #111111;
           margin: 0; padding: 32px 20px; text-align: center; }
    h1 { color: #111111; font-size: 28px; }
    p { color: #666666; line-height: 1.6; }
    button { background: #111111; color: #ffffff; border: 0; border-radius: 12px;
             padding: 12px 20px; font-size: 16px; font-weight: 600; }
    #out { margin-top: 16px; font-family: monospace; }
  </style>
</head>
<body>
  <h1>It works!</h1>
  <p>Your Express website is running in Node.js, right on your phone.<br>
     No computer. No terminal commands.</p>
  <button onclick="ask()">Ask the server</button>
  <div id="out"></div>
  <script>
    async function ask() {
      const r = await fetch('/api/hello');
      const j = await r.json();
      document.getElementById('out').textContent = j.message;
    }
  </script>
</body>
</html>
"""
}
