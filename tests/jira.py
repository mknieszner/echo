from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from email.parser import BytesParser
import json
import http.client
from urllib.parse import urlparse, parse_qs
from threading import Event, Lock

down = Event()
lock = Lock()
usage = []

files = []

class Jira(BaseHTTPRequestHandler):
    def send(self, body):
        data = body if isinstance(body, bytes) else json.dumps(body).encode()
        self.send_response(200)
        self.send_header("Content-Type","application/octet-stream" if isinstance(body,bytes) else "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def forward_responses(self):
        # Test-only fixed destination. Do not retain prompts, completions or credentials.
        body = self.rfile.read(int(self.headers['Content-Length']))
        conn = http.client.HTTPSConnection('api.openai.com', timeout=90)
        try:
            conn.request('POST','/v1/responses',body,{'Content-Type':'application/json',
                         'Authorization':self.headers['Authorization'],'Accept':'text/event-stream'})
            res = conn.getresponse()
            self.send_response(res.status)
            self.send_header('Content-Type',res.getheader('Content-Type','text/event-stream'))
            self.end_headers()
            for line in res:
                if line.startswith(b'data: ') and b'response.completed' in line:
                    data = json.loads(line[6:])
                    if data.get('type')=='response.completed':
                        usage.append(data['response']['usage'])
                self.wfile.write(line)
        finally:
            conn.close()

    def do_POST(self):
        if self.path=='/v1/responses':
            return self.forward_responses()
        if self.path == '/v1/chat/completions':
            self.rfile.read(int(self.headers['Content-Length']))
            self.send_response(200)
            self.send_header('Content-Type','text/event-stream')
            self.end_headers()
            for delta, reason in [({'role':'assistant','content':'Co dalej?'},None),({},'stop')]:
                chunk = dict(id='chatcmpl-demo',model='demo',object='chat.completion.chunk',created=1,
                             choices=[dict(index=0,delta=delta,finish_reason=reason)])
                self.wfile.write(('data: '+json.dumps(chunk)+'\n\n').encode())
            self.wfile.write(b'data: [DONE]\n\n')
            return
        assert self.path == '/rest/api/2/issue/TEST-1/attachments'
        assert self.headers["X-Atlassian-Token"] == 'no-check'
        if self.headers.get('Transfer-Encoding') == 'chunked':
            body = b''
            while size := int(self.rfile.readline(),16):
                body += self.rfile.read(size)
                self.rfile.readline()
            self.rfile.readline()
        else:
            body = self.rfile.read(int(self.headers['Content-Length']))
        if down.is_set():
            return self.send_error(503)
        form = BytesParser().parsebytes(b"Content-Type: " + self.headers['Content-Type'].encode() + b"\r\n\r\n" + body)
        part = form.get_payload(0)
        data = part.get_payload(decode=True)
        assert data.startswith(b'FBA1')
        with lock:
            meta = dict(filename=part.get_filename(), id=str(len(files)))
            files.append((meta,data))
        self.send([meta])

    def do_GET(self):
        if self.path=='/test/usage':
            return self.send(usage)
        if self.path in ('/test/up','/test/down'):
            down.set() if self.path.endswith('down') else down.clear()
            return self.send({})
        if '/issue/' in self.path:
            if urlparse(self.path).path != '/rest/api/2/issue/TEST-1':
                return self.send_error(404)
            names = parse_qs(urlparse(self.path).query)['fields'][0].split(',')
            fields = {
                'attachment': [f[0] for f in files],
                'summary': 'CRM Demo',
                'description': 'Prowadzisz wywiad UX po polsku o fikcyjnym systemie CRM Demo do obsługi kontaktów i szans sprzedaży. Pytaj krótko, jedno pytanie na raz. Nie proś o dane osobowe, identyfikatory ani poufne informacje. Jeśli użytkownik kończy, podziękuj i dopisz [END].',
                'customfield_10001': 'Pracownik ocenił {{systemName}} na {{rating}}/5. Zadaj jedno krótkie, neutralne pytanie o powód oceny. Nie pytaj ponownie o ocenę.',
            }
            self.send(dict(fields={k: fields[k] for k in names if k in fields}))
        else:
            self.send(files[int(self.path.split('/')[-1])][1])

ThreadingHTTPServer.request_queue_size = 100
ThreadingHTTPServer(('127.0.0.1',18089),Jira).serve_forever()
