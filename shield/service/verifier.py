"""Single-account, offline reference verifier. Never deployed or bundled in a client."""
from dataclasses import dataclass
from typing import Protocol
from hashlib import sha256
import hmac
import secrets
import threading
import time

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

ACTION = b'shield.demo.v1|Approve 15 demo points for Fictional Co|'
PACKAGE = 'local.shield.finance'


class Refused(Exception):
    """Generic outward failure. Never include client data."""


@dataclass(frozen=True)
class Claims:
    # Return only from a trusted, independently authenticated vendor adapter.
    package: str
    signer: bytes
    binding: bytes
    device_key: bytes
    release: int
    trusted_device: bool
    hardware_key: bool


class Provider(Protocol):
    def verify(self, evidence: bytes) -> Claims:
        """Authenticate provider response, freshness, trust chain and revocation.
        The adapter must reject malformed, stale, missing and unrecognized signals.
        """
        ...


def fingerprint(key):
    return sha256(key.public_bytes(serialization.Encoding.DER,
                                  serialization.PublicFormat.SubjectPublicKeyInfo)).digest()


class Account:
    """The owner service must bind this instance to one authenticated account.
    A server-side event issues a single-use enrollment grant. Clients cannot mint grants.
    """
    def __init__(self, provider: Provider, signer: bytes, clock=time.monotonic):
        if type(signer) is not bytes or len(signer)!=32:
            raise ValueError('invalid policy')
        self.provider, self.signer, self.clock = provider, signer, clock
        self.lock = threading.Lock()
        self.epoch = 0
        self.grant = self.pending = self.session = self.key = None

    def _check(self, evidence, expected, key):
        if type(evidence) is not bytes or not 0<len(evidence)<=16384:
            raise Refused
        try:
            c = self.provider.verify(evidence)
        except Exception:
            raise Refused from None
        if not (isinstance(c, Claims) and c.package==PACKAGE and c.signer==self.signer
                and c.binding==expected and c.device_key==fingerprint(key)
                and type(c.release) is int and c.release==2 and c.trusted_device is True
                and c.hardware_key is True):
            raise Refused

    def issue_grant(self):
        # Administrative entry point after independent account authentication only.
        with self.lock:
            self.epoch+=1
            grant=secrets.token_bytes(32)
            self.grant=(sha256(grant).digest(),self.clock())
            return grant

    def enroll(self, grant, key, evidence):
        with self.lock:
            if not self.grant or type(grant) is not bytes or len(grant)!=32:
                raise Refused
            ident,when=self.grant
            if not hmac.compare_digest(sha256(grant).digest(),ident):
                raise Refused
            self.grant=None
            if not isinstance(key,ec.EllipticCurvePublicKey) or not isinstance(key.curve,ec.SECP256R1):
                raise Refused
            epoch=self.epoch
        self._check(evidence,ident,key)
        with self.lock:
            if self.epoch!=epoch or not 0<=self.clock()-when<60:
                raise Refused
            self.epoch+=1
            self.key=key
            self.pending=None
            return self._mint()

    def _mint(self):
        token=secrets.token_bytes(32)
        self.session=(sha256(token).digest(), self.clock())
        return token

    def _session(self, token):
        if (not self.session or type(token) is not bytes or len(token)!=32
                or not hmac.compare_digest(sha256(token).digest(),self.session[0])
                or not 0<=self.clock()-self.session[1]<300):
            raise Refused

    def challenge(self, token):
        with self.lock:
            self._session(token)
            self.epoch+=1
            msg=ACTION+secrets.token_bytes(32)
            self.pending=(msg,self.clock())
            return msg

    def authorize(self, token, signature, evidence):
        with self.lock:
            self._session(token)
            if not self.pending:
                raise Refused
            msg,when=self.pending
            self.pending=None
            if type(signature) is not bytes or not 1<=len(signature)<=80:
                raise Refused
            try:
                self.key.verify(signature,msg,ec.ECDSA(hashes.SHA256()))
            except (InvalidSignature,ValueError):
                raise Refused from None
            key,epoch=self.key,self.epoch
        self._check(evidence,sha256(msg).digest(),key)
        with self.lock:
            self._session(token)
            if self.epoch!=epoch or not 0<=self.clock()-when<60:
                raise Refused
            return self._mint()  # success rotates bearer and invalidates old one

    def revoke(self):
        with self.lock:
            self.epoch+=1
            self.grant=self.pending=self.session=self.key=None
