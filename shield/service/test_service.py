"""Fixture only. Opaque handles resolve to server-owned synthetic claims."""
from concurrent.futures import ThreadPoolExecutor
from dataclasses import replace
import unittest
from verifier import Account,Claims,Refused,PACKAGE,ec,sha256,fingerprint,hashes,secrets


class Fixture:
    def __init__(self):
        self.table={}

    def prepare(self,claims):
        handle=secrets.token_bytes(32)
        self.table[handle]=claims
        return handle

    def verify(self,handle):
        return self.table.pop(handle)


class Test(unittest.TestCase):
    def setUp(self):
        self.now=100
        self.device=ec.generate_private_key(ec.SECP256R1())
        self.pub=self.device.public_key()
        self.provider=Fixture()
        self.cert=secrets.token_bytes(32)
        self.a=Account(self.provider,self.cert,lambda:self.now)
        g=self.a.issue_grant()
        self.t=self.a.enroll(g,self.pub,self.proof(g))
        self.msg=self.a.challenge(self.t)

    def proof(self,msg,**changes):
        c=Claims(PACKAGE,self.cert,sha256(msg).digest(),fingerprint(self.pub),2,True,True)
        return self.provider.prepare(replace(c,**changes))

    def sign(self,msg):
        return self.device.sign(msg,ec.ECDSA(hashes.SHA256()))

    def approve(self):
        return self.a.authorize(self.t,self.sign(self.msg),self.proof(self.msg))

    def test_rotation(self):
        fresh=self.approve()
        with self.assertRaises(Refused): self.a.challenge(self.t)
        self.assertNotEqual(self.a.challenge(fresh),self.msg)

    def test_concurrent(self):
        def use(_):
            try: self.approve(); return 1
            except Refused: return 0
        with ThreadPoolExecutor(8) as pool:
            self.assertEqual(sum(pool.map(use,range(16))),1)

    def test_expiration(self):
        self.now+=60
        self.assertRaises(Refused,self.approve)

    def test_session_expiration(self):
        self.now+=300
        self.assertRaises(Refused,self.a.challenge,self.t)

    def test_revoked(self):
        self.a.revoke()
        self.assertRaises(Refused,self.approve)

    def test_stale(self):
        self.a.challenge(self.t)
        self.assertRaises(Refused,self.approve)

    def test_changed_recipient(self):
        self.assertRaises(Refused,self.a.authorize,self.t,self.sign(self.msg.replace(b'Co',b'Ltd')),self.proof(self.msg))

    def test_integrity(self):
        for override in [dict(package='wrong'),dict(release=1),dict(signer=b''),dict(binding=b''),
                         dict(device_key=b''),dict(trusted_device=False),dict(hardware_key=False)]:
            msg=self.a.challenge(self.t)
            self.assertRaises(Refused,self.a.authorize,self.t,self.sign(msg),self.proof(msg,**override))

    def test_unavailable(self):
        self.assertRaises(Refused,self.a.authorize,self.t,self.sign(self.msg),b'no-provider')
        self.assertRaises(Refused,self.approve)

    def test_grant_replay(self):
        g=self.a.issue_grant()
        self.a.enroll(g,self.pub,self.proof(g))
        self.assertRaises(Refused,self.a.enroll,g,self.pub,self.proof(g))
        self.assertRaises(Refused,self.approve)

    def test_bad_enrollment_preserves_session(self):
        g=self.a.issue_grant()
        self.assertRaises(Refused,self.a.enroll,g,self.pub,self.proof(g,hardware_key=False))
        self.approve()

    def test_revoke_during_provider_call(self):
        import threading
        entered,proceed=threading.Event(),threading.Event()
        check=self.provider.verify
        def wait(handle):
            entered.set()
            if not proceed.wait(3): raise Refused
            return check(handle)
        self.provider.verify=wait
        with ThreadPoolExecutor(2) as pool:
            work=pool.submit(self.approve)
            self.assertTrue(entered.wait(2))
            pool.submit(self.a.revoke).result(timeout=1)
            proceed.set()
            self.assertRaises(Refused,work.result)

    def test_restart(self):
        self.a=Account(self.provider,self.cert,lambda:self.now)
        self.assertRaises(Refused,self.approve)

    def test_limit(self):
        self.assertRaises(Refused,self.a.authorize,self.t,self.sign(self.msg),b'x'*16385)


if __name__=='__main__': unittest.main(verbosity=2)
