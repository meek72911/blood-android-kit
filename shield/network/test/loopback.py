"""Synthetic ephemeral CA and two local HTTPS servers. No external requests."""
import datetime, ipaddress, pathlib, ssl, subprocess, sys, tempfile, threading
from contextlib import ExitStack
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from cryptography import x509
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives import hashes,serialization

class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args): pass
    def do_GET(self):
        self.server.calls.append(self.path)
        data=b'X'*65 if self.path=='/large' else b'OK'
        self.send_response(302 if self.path=='/redirect' else 200)
        if self.path=='/redirect': self.send_header('Location','/unexpected')
        self.send_header('Content-Length',str(len(data)))
        self.end_headers()
        self.wfile.write(data)

def key(): return ec.generate_private_key(ec.SECP256R1())
def name(label): return x509.Name([x509.NameAttribute(x509.NameOID.COMMON_NAME,label)])
now=datetime.datetime.now(datetime.timezone.utc)
ca=key()
def cert(subject,priv,san=None):
    builder=(x509.CertificateBuilder().subject_name(name(subject)).issuer_name(name('test root'))
             .serial_number(x509.random_serial_number()).public_key(priv.public_key())
             .not_valid_before(now-datetime.timedelta(minutes=5)).not_valid_after(now+datetime.timedelta(hours=1))
             .add_extension(x509.BasicConstraints(ca=san is None,path_length=None),critical=True))
    if san: builder=builder.add_extension(x509.SubjectAlternativeName([san]),critical=False)
    return builder.sign(ca,hashes.SHA256()).public_bytes(serialization.Encoding.PEM)
with tempfile.TemporaryDirectory() as directory, ExitStack() as stack:
    d=pathlib.Path(directory)
    (d/'root').write_bytes(cert('test root',ca))
    servers=[]
    for san in [x509.IPAddress(ipaddress.ip_address('127.0.0.1')),x509.DNSName('wrong.example.test')]:
        priv=key()
        (d/'server').write_bytes(cert('test server',priv,san)+priv.private_bytes(
            serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()))
        ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(str(d/'server'))
        server=stack.enter_context(ThreadingHTTPServer(('127.0.0.1',0),Handler))
        server.calls=[]
        server.socket=ctx.wrap_socket(server.socket,server_side=True)
        servers.append(server)
        threading.Thread(target=server.serve_forever,daemon=True).start()
        stack.callback(server.shutdown)
    subprocess.run(['java','-cp',sys.argv[1],'local.shield.Loopback',str(d/'root'),
                    *(str(server.server_port) for server in servers)],check=True,timeout=40)
    if servers[0].calls!=['/valid','/redirect','/large'] or servers[1].calls:
        raise RuntimeError('unexpected requests')
