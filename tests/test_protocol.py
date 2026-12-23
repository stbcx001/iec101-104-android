# -*- coding: utf-8 -*-
"""IEC 101/104 协议解析回归测试（直接针对 app/protocol 引擎）。

运行： python tests/test_protocol.py
"""
import datetime
import os
import sys
import unittest

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "android", "app", "src", "main", "python"))

from app import engine                       # noqa: E402
from app.protocol import asdu as A           # noqa: E402
from app.protocol import constants as C      # noqa: E402
from app.protocol import frame as F          # noqa: E402


def cp56_bytes(year=2026, month=12, day=23, hour=0, minute=30, second=5, ms=123):
    """构造厂商/现场常用的 CP56Time2a 字节（年放在第 7 字节，与现场报文一致）。"""
    msec = second * 1000 + ms
    return bytes([msec & 0xFF, (msec >> 8) & 0x3F, minute & 0x3F, hour & 0x1F,
                  day & 0x1F, month & 0x0F, (year - 2000) & 0x7F])


def asdu_bytes(ti, vsq, cot, ca, data, cot_size=2, ca_size=2):
    return bytes([ti, vsq]) + cot.to_bytes(cot_size, "little") + \
        ca.to_bytes(ca_size, "little") + bytes(data)


def frame101_variable(asdu, ctrl=0x43, la=1, addr=0x01):
    body = bytes([ctrl]) + addr.to_bytes(la, "little") + asdu
    cs = sum(body) & 0xFF
    return bytes([0x68, len(body), len(body), 0x68]) + body + bytes([cs, 0x16])


def frame101_fixed(ctrl, la=1, addr=0x01):
    body = bytes([ctrl]) + addr.to_bytes(la, "little")
    return bytes([0x10]) + body + bytes([sum(body) & 0xFF, 0x16])


def frame104_u(func):
    return bytes([0x68, 0x04, func, 0x00, 0x00, 0x00])


def frame104_s(recv_seq):
    return bytes([0x68, 0x04, 0x01, 0x00, (recv_seq << 1) & 0xFE, (recv_seq >> 7) & 0xFF])


def frame104_i(send_seq, recv_seq, asdu):
    ctrl = bytes([(send_seq << 1) & 0xFE, (send_seq >> 7) & 0xFF,
                  (recv_seq << 1) & 0xFE, (recv_seq >> 7) & 0xFF])
    return bytes([0x68, 4 + len(asdu)]) + ctrl + asdu


class Test101Frames(unittest.TestCase):
    def test_variable_frame_and_layout(self):
        # SQ=1, 2 个短浮点遥测（IOA 3 字节）
        body = bytes([0x0D, 0x82, 0x14, 0x00, 0xCA, 0xFE]) + (0x4001).to_bytes(3, "little") + \
            b"\x00\x00\x80\x3F\x00" + b"\x00\x00\x20\x40\x00"
        raw = frame101_variable(body, la=1)
        frames, left = F.extract_frames(raw)
        self.assertEqual(left, 0)
        self.assertEqual(len(frames), 1)
        self.assertTrue(frames[0].checksum_ok)
        self.assertEqual(frames[0].kind, "variable")
        self.assertTrue(F.detect_protocol(frames) == "101")
        layout = F.detect_layout(frames, "101")
        self.assertEqual((layout.la_size, layout.cot_size, layout.ca_size, layout.ioa_size),
                         (1, 2, 2, 3))
        asdu = A.parse_asdu(F.split_asdu(frames[0], layout), layout)
        self.assertEqual(asdu.ti, 0x0D)
        self.assertEqual([(o.ioa, o.text) for o in asdu.objects],
                         [(0x4001, "1"), (0x4002, "2.5")])

    def test_two_byte_link_address_and_two_byte_ioa(self):
        body = bytes([0x0D, 0x02, 0x14, 0x00, 0x71, 0x00, 0x01, 0x40,
                      0x87, 0x35, 0xB5, 0x40, 0x00,
                      0x02, 0x40, 0x00, 0x00, 0x20, 0x40, 0x00])
        raw = frame101_variable(body, la=2, addr=0x0071)
        frames, left = F.extract_frames(raw)
        self.assertEqual((len(frames), left), (1, 0))
        layout = F.detect_layout(frames, "101")
        self.assertEqual((layout.la_size, layout.cot_size, layout.ca_size, layout.ioa_size),
                         (2, 2, 2, 2))
        asdu = A.parse_asdu(F.split_asdu(frames[0], layout), layout)
        self.assertEqual([(o.ioa, o.text) for o in asdu.objects],
                         [(0x4001, "5.662784099578857"), (0x4002, "2.5")])

    def test_fixed_frame_and_vendor_login(self):
        fixed = frame101_fixed(0x4B, la=2, addr=0x0071)   # PRM=1 FC=11 请求用户数据1级
        frames, left = F.extract_frames(fixed)
        self.assertEqual((len(frames), left), (1, 0))
        self.assertEqual(frames[0].kind, "fixed")
        layout = F.Layout(proto="101", la_size=2, cot_size=2, ca_size=2, ioa_size=2)
        info = F.parse_link(frames[0], layout)
        self.assertEqual(info.frame_type, "固定帧")
        self.assertEqual(info.link_addr, 0x0071)
        self.assertIn("请求用户数据(1级)", info.detail)

        # 厂商登录帧 10 C7 ID-lo ID-hi CS 16
        login_body = bytes([0xC7, 0x34, 0x12])
        login = bytes([0x10]) + login_body + bytes([sum(login_body) & 0xFF, 0x16])
        lframes, lleft = F.extract_frames(login)
        self.assertEqual((len(lframes), lleft), (1, 0))
        linfo = F.parse_link(lframes[0], layout)
        self.assertIn("厂商登录(0xC7)", linfo.detail)
        self.assertIn("设备ID=4660(0x1234)", linfo.detail)

    def test_bad_checksum_and_noise(self):
        body = asdu_bytes(0x64, 0x01, 0x07, 0x0071, b"\x00\x00\x14")
        good = frame101_variable(body)
        bad = bytearray(good)
        bad[-2] ^= 0xFF
        stream = b"\xAA\xBB\x00\x11" + good + b"\xEE" + bytes(bad) + b"\x99"
        frames, left = F.extract_frames(stream)
        self.assertEqual(len(frames), 2)
        self.assertTrue(frames[0].checksum_ok)
        self.assertFalse(frames[1].checksum_ok)
        self.assertEqual(left, 6)

    def test_ti64_cbo_ta1_time(self):
        self.assertEqual(C.ELEMENT_SIZE[64], 11)
        body = (0x4001).to_bytes(3, "little") + b"\x01\x00\x00\x00" + \
            cp56_bytes(2026, 12, 23, 0, 30, 5, 123)
        layout = F.layout_defaults("101")
        asdu = A.parse_asdu(asdu_bytes(64, 0x01, 0x06, 0x0001, body), layout)
        self.assertEqual(asdu.error, "")
        self.assertEqual(len(asdu.objects), 1)
        obj = asdu.objects[0]
        self.assertEqual(obj.text, "0x00000001")
        self.assertEqual(obj.time, "2026-12-23 00:30:05.123")
        self.assertEqual(obj.quality, "")
        self.assertEqual(obj.kind, C.K_BIT32)


class Test101VendorExtras(unittest.TestCase):
    def setUp(self):
        self.layout = F.Layout(proto="101", la_size=1, cot_size=2, ca_size=2, ioa_size=2)
        self.allow_266 = True

    def decode(self, ti, vsq, data, cot=0x06):
        raw = asdu_bytes(ti, vsq, cot, 0x0071, data)
        return A.parse_asdu(raw, self.layout)

    def test_switch_zone_c8(self):
        asdu = self.decode(0xC8, 0x01, b"\x00\x00\x02\x00")
        self.assertEqual(asdu.note, "切换定值区：区号=2")
        self.assertEqual(len(asdu.objects), 1)
        self.assertEqual(asdu.objects[0].text, "区号=2")
        self.assertEqual(asdu.category, "dze")

    def test_call_task_cc(self):
        t = cp56_bytes()
        data = b"\x00\x00" + bytes([3]) + t + t
        asdu = self.decode(0xCC, 0x01, data)
        self.assertEqual(asdu.note, "召唤任务请求")
        self.assertEqual(len(asdu.objects), 1)
        self.assertIn("任务类型=3", asdu.objects[0].text)
        self.assertIn("2026-12-23 00:30:05.123", asdu.objects[0].text)
        self.assertEqual(asdu.category, "zz")

    def test_call_point_cd(self):
        data = b"".join(i.to_bytes(2, "little") for i in (0x6001, 0x6002, 0x6003))
        asdu = self.decode(0xCD, 0x03, data)
        self.assertEqual(asdu.note, "召唤点：共3个")
        self.assertEqual([o.ioa for o in asdu.objects], [0x6001, 0x6002, 0x6003])

    def test_call_event_d0(self):
        t = cp56_bytes()
        data = b"\x00\x00" + (0x0102).to_bytes(2, "little") + t + t
        asdu = self.decode(0xD0, 0x01, data)
        self.assertEqual(asdu.note, "召唤事件请求")
        self.assertIn("事件类型=258", asdu.objects[0].text)


class Test104Frames(unittest.TestCase):
    def test_i_s_u_frames_and_link(self):
        body = bytes([0x0D, 0x01, 0x03, 0x00, 0x01, 0x00]) + \
            (0x400001).to_bytes(3, "little") + b"\x00\x00\x48\x41\x00"
        i1 = frame104_i(1, 0, body)
        i2 = frame104_i(2, 0, body)
        s = frame104_s(2)
        u = frame104_u(0x07)
        stream = i1 + i2 + s + u
        frames, left = F.extract_frames(stream)
        self.assertEqual(left, 0)
        self.assertEqual([f.kind for f in frames], ["i", "i", "s", "u"])
        self.assertTrue(all(f.proto == "104" for f in frames))
        self.assertEqual(F.detect_protocol(frames), "104")
        layout = F.detect_layout(frames, "104")
        self.assertEqual((layout.cot_size, layout.ca_size, layout.ioa_size), (2, 2, 3))
        info = F.parse_link(frames[1], layout)
        self.assertEqual(info.frame_type, "I帧(信息帧)")
        self.assertIn("N(S)=2", info.detail)
        self.assertIn("N(R)=0", info.detail)
        sinfo = F.parse_link(frames[2], layout)
        self.assertEqual(sinfo.frame_type, "S帧(监视帧)")
        self.assertIn("N(R)=2", sinfo.detail)
        uinfo = F.parse_link(frames[3], layout)
        self.assertEqual(uinfo.frame_type, "U帧(控制帧)")
        self.assertEqual(uinfo.detail, "STARTDT 激活")
        asdu = A.parse_asdu(F.split_asdu(frames[0], layout), layout)
        self.assertEqual(asdu.error, "")
        self.assertEqual(len(asdu.objects), 1)
        self.assertEqual(asdu.objects[0].ioa, 0x400001)
        self.assertEqual(asdu.objects[0].text, "12.5")
        self.assertEqual(asdu.objects[0].quality, "有效")

    def test_malformed_104_i_frame_rejected(self):
        # I 帧 L=4 没有 ASDU，不应被识别为有效 I 帧
        frames, left = F.extract_frames(bytes([0x68, 0x04, 0x00, 0x00, 0x00, 0x00]))
        self.assertEqual(frames, [])
        self.assertEqual(left, 6)

    def test_104_noise_and_wrapped_line(self):
        asdu = asdu_bytes(0x64, 0x01, 0x07, 0x0001, b"\x00\x00\x00\x14")
        frame = frame104_i(0, 0, asdu)
        stream = b"\x02\x00" + frame + b"\x00"
        frames, left = F.extract_frames(stream)
        self.assertEqual(len(frames), 1)
        self.assertEqual(left, 3)


class TestEngineHelpers(unittest.TestCase):
    def test_parse_ts_fast_path(self):
        self.assertEqual(engine.parse_ts("2026-12-02 09:23:11.372"),
                         datetime.datetime(2026, 12, 2, 9, 23, 11, 372000))
        self.assertEqual(engine.parse_ts("2026-12-02 09:23:11"),
                         datetime.datetime(2026, 12, 2, 9, 23, 11))
        self.assertEqual(engine.parse_ts("2026-12-02 09:23"),
                         datetime.datetime(2026, 12, 2, 9, 23))
        self.assertEqual(engine.parse_ts_input("2026/12/2 9:23:11.5"),
                         datetime.datetime(2026, 12, 2, 9, 23, 11, 500000))
        self.assertIsNone(engine.parse_ts("not a time"))
        self.assertIsNone(engine.parse_ts(""))

    def test_split_log_line_tokens(self):
        parsed = engine.split_log_line("2026-12-02 09:23:11.372  TX_006 :  10 42 f3 00 35 16")
        self.assertEqual(parsed[0], "2026-12-02 09:23:11.372")
        self.assertEqual(parsed[1], "TX")
        self.assertEqual(parsed[2], bytes.fromhex("1042f3003516"))
        # 非两位十六进制串不会被误切（如 TX_006 中的 006 / AABB）
        parsed = engine.split_log_line("2026-12-02 09:23:11.372 RX AABB 10 20")
        self.assertEqual(parsed[2], bytes.fromhex("1020"))
        self.assertIsNone(engine.split_log_line("2026-12-02 09:23:11.372 RX only text"))


if __name__ == "__main__":
    unittest.main(verbosity=2)
