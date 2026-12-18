import socket
import struct
import threading
import time
import tkinter as tk

try:
    import vgamepad as vg
except Exception:
    vg = None

PORT = 9876

def local_ip():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(('8.8.8.8', 80))
        return s.getsockname()[0]
    except Exception:
        try:
            return socket.gethostbyname(socket.gethostname())
        except Exception:
            return '127.0.0.1'
    finally:
        s.close()

def scale_axis(v):
    return max(-32767, min(32767, int(v / 127.0 * 32767)))

class App:
    def __init__(self, root):
        self.root = root
        self.root.title('StikHP Server v1')
        self.root.geometry('440x300')
        self.root.resizable(False, False)
        self.count = 0
        self.last_seen = 0
        self.error = ''
        self.gamepad = None

        tk.Label(root, text='StikHP Server v1', font=('Segoe UI', 16, 'bold')).pack(pady=(14, 4))
        tk.Label(root, text='IP PC ini: ' + local_ip(), font=('Segoe UI', 13)).pack()
        tk.Label(root, text='Port UDP: ' + str(PORT)).pack(pady=(0, 8))
        self.status = tk.Label(root, text='Menunggu HP ...', font=('Segoe UI', 12))
        self.status.pack(pady=6)
        self.info = tk.Label(root, text='Paket masuk: 0')
        self.info.pack()

        if vg is None:
            self.gamepad = None
            msg = 'vgamepad belum ada.\nInstall ViGEmBus dulu, lalu di CMD: pip install vgamepad\nTutup dan jalankan lagi server ini.'
            tk.Label(root, text=msg, fg='red', wraplength=400).pack(pady=12)
        else:
            try:
                self.gamepad = vg.VX360Gamepad()
                tk.Label(root, text='Stik Xbox virtual siap.', fg='green').pack(pady=10)
            except Exception as e:
                self.error = str(e)
                tk.Label(root, text='Gagal bikin stik virtual. ViGEmBus sudah install?\n' + str(e), fg='red', wraplength=400).pack(pady=12)

        tk.Button(root, text='Reset stik', command=self.reset_pad, width=18).pack(pady=8)
        tk.Label(root, text='HP dan PC harus satu WiFi. Izinkan Python di Windows Firewall.', wraplength=400).pack(pady=4)

        t = threading.Thread(target=self.recv_loop, daemon=True)
        t.start()
        self.poll()

    def reset_pad(self):
        if self.gamepad is not None:
            try:
                self.gamepad.reset()
                self.gamepad.update()
            except Exception as e:
                self.error = str(e)

    def poll(self):
        now = time.time()
        if self.last_seen and now - self.last_seen < 2:
            self.status.config(text='HP terhubung', fg='green')
        elif self.last_seen:
            self.status.config(text='HP putus / diam', fg='orange')
        else:
            self.status.config(text='Menunggu HP ...', fg='black')
        text = 'Paket masuk: ' + str(self.count)
        if self.error:
            text += '\nError: ' + self.error
        self.info.config(text=text)
        self.root.after(250, self.poll)

    def recv_loop(self):
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        try:
            sock.bind(('0.0.0.0', PORT))
        except Exception as e:
            self.error = 'Port gagal dibuka: ' + str(e)
            return
        while True:
            try:
                data, addr = sock.recvfrom(64)
            except Exception as e:
                self.error = str(e)
                break
            if len(data) < 9:
                continue
            self.count += 1
            self.last_seen = time.time()
            if self.gamepad is not None:
                try:
                    self.apply_packet(data[:9])
                except Exception as e:
                    self.error = str(e)

    def apply_packet(self, data):
        buttons, hat, lx, ly, rx, ry, lt, rt = struct.unpack('<HBbbbbBB', data)
        hat = hat & 0x0F
        g = self.gamepad
        mapping = [
            (0, vg.XUSB_BUTTON.XUSB_GAMEPAD_A),
            (1, vg.XUSB_BUTTON.XUSB_GAMEPAD_B),
            (2, vg.XUSB_BUTTON.XUSB_GAMEPAD_X),
            (3, vg.XUSB_BUTTON.XUSB_GAMEPAD_Y),
            (4, vg.XUSB_BUTTON.XUSB_GAMEPAD_LEFT_SHOULDER),
            (5, vg.XUSB_BUTTON.XUSB_GAMEPAD_RIGHT_SHOULDER),
            (6, vg.XUSB_BUTTON.XUSB_GAMEPAD_BACK),
            (7, vg.XUSB_BUTTON.XUSB_GAMEPAD_START),
            (8, vg.XUSB_BUTTON.XUSB_GAMEPAD_LEFT_THUMB),
            (9, vg.XUSB_BUTTON.XUSB_GAMEPAD_RIGHT_THUMB),
        ]
        for bit, btn in mapping:
            if buttons & (1 << bit):
                g.press_button(button=btn)
            else:
                g.release_button(button=btn)

        dpad = {
            0: ['UP'],
            1: ['UP', 'RIGHT'],
            2: ['RIGHT'],
            3: ['DOWN', 'RIGHT'],
            4: ['DOWN'],
            5: ['DOWN', 'LEFT'],
            6: ['LEFT'],
            7: ['UP', 'LEFT'],
        }.get(hat, [])
        dpad_buttons = {
            'UP': vg.XUSB_BUTTON.XUSB_GAMEPAD_DPAD_UP,
            'DOWN': vg.XUSB_BUTTON.XUSB_GAMEPAD_DPAD_DOWN,
            'LEFT': vg.XUSB_BUTTON.XUSB_GAMEPAD_DPAD_LEFT,
            'RIGHT': vg.XUSB_BUTTON.XUSB_GAMEPAD_DPAD_RIGHT,
        }
        for name, btn in dpad_buttons.items():
            if name in dpad:
                g.press_button(button=btn)
            else:
                g.release_button(button=btn)

        g.left_joystick(x_value=scale_axis(lx), y_value=scale_axis(-ly))
        g.right_joystick(x_value=scale_axis(rx), y_value=scale_axis(-ry))
        g.left_trigger(value=int(lt))
        g.right_trigger(value=int(rt))
        g.update()

if __name__ == '__main__':
    root = tk.Tk()
    app = App(root)
    root.mainloop()
