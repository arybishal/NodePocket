const express = require('express');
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
