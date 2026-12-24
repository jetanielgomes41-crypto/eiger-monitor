"""Opens the app's page in a browser, for testing: python tools/web/serve.py, then http://localhost:8130/ui/"""
import http.server, os, sys
R=os.path.join(os.path.dirname(__file__),'../..'); A=os.path.join(R,'app/src/main/assets')
class H(http.server.SimpleHTTPRequestHandler):
    def __init__(s,*a): super().__init__(*a,directory=A)
    def log_message(s,*a): pass
    def do_GET(s):
        p=s.path.split('?')[0]
        if p=='/engine.js': b=open(os.path.join(R,'tools/web/engine.js'),'rb').read(); t='text/javascript'
        elif p in('/ui/','/ui/index.html'): b=open(A+'/ui/index.html','rb').read().replace(b'<script src="lang.js">',b'<script src="/engine.js"></script><script src="lang.js">'); t='text/html'
        else: return super().do_GET()
        s.send_response(200); s.send_header('Content-Type',t); s.send_header('Content-Length',str(len(b))); s.send_header('Cache-Control','no-store'); s.end_headers(); s.wfile.write(b)
if __name__=='__main__': http.server.ThreadingHTTPServer(('127.0.0.1',int(sys.argv[1]) if len(sys.argv)>1 else 8130),H).serve_forever()
