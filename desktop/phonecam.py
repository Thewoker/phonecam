"""PhoneCam escritorio: recibe la camara del celular por WiFi y la publica como camara virtual.
Usa el driver de la Camara Virtual de OBS (hay que tener OBS Studio instalado, no hace falta abrirlo)."""
import socket, threading, time, urllib.request
import tkinter as tk
from tkinter import ttk
import numpy as np, cv2, pyvirtualcam
from PIL import Image, ImageTk

DISCOVERY_PORT = 45454


class Receiver(threading.Thread):
    def __init__(self, url, on_frame, on_status):
        super().__init__(daemon=True)
        self.url, self.on_frame, self.on_status, self.stop_flag = url, on_frame, on_status, False

    def run(self):
        while not self.stop_flag:
            try:
                self.on_status("Conectando a " + self.url)
                with urllib.request.urlopen(self.url, timeout=5) as r:
                    buf = b""
                    while not self.stop_flag:
                        chunk = r.read(65536)
                        if not chunk:
                            break
                        buf += chunk
                        a = buf.find(b"\xff\xd8")
                        b = buf.find(b"\xff\xd9", a + 2)
                        while a != -1 and b != -1:
                            jpg, buf = buf[a:b + 2], buf[b + 2:]
                            img = cv2.imdecode(np.frombuffer(jpg, np.uint8), cv2.IMREAD_COLOR)
                            if img is not None:
                                self.on_frame(img)
                            a = buf.find(b"\xff\xd8")
                            b = buf.find(b"\xff\xd9", a + 2)
            except Exception as e:
                self.on_status(f"Sin conexion ({e.__class__.__name__}), reintentando...")
                time.sleep(1.5)


class App:
    def __init__(self, root):
        self.root, self.phones, self.receiver, self.cam = root, {}, None, None
        self.latest, self.frames, self.fps = None, 0, 0
        root.title("PhoneCam")
        top = ttk.Frame(root, padding=8); top.pack(fill="x")
        ttk.Label(top, text="Celular:").pack(side="left")
        self.combo = ttk.Combobox(top, width=38); self.combo.pack(side="left", padx=6)
        ttk.Button(top, text="Conectar", command=self.connect).pack(side="left")
        ttk.Button(top, text="Desconectar", command=self.disconnect).pack(side="left", padx=4)
        self.mirror = tk.BooleanVar(value=False)
        ttk.Checkbutton(top, text="Espejo", variable=self.mirror).pack(side="left", padx=6)
        self.rotation = 0
        self.rot_btn = ttk.Button(top, text="Rotar: 0°", command=self.rotate)
        self.rot_btn.pack(side="left")
        self.view = ttk.Label(root); self.view.pack(padx=8)
        self.status = ttk.Label(root, text="Buscando celulares en la red... (o escribi la IP, ej: 192.168.0.15)", padding=8)
        self.status.pack(fill="x")
        threading.Thread(target=self.discover, daemon=True).start()
        threading.Thread(target=self.vcam_loop, daemon=True).start()
        self.ui_tick()

    def discover(self):
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        s.bind(("", DISCOVERY_PORT))
        while True:
            data, (ip, _) = s.recvfrom(256)
            parts = data.decode(errors="ignore").split(" ", 2)
            if parts[0] == "PHONECAM" and len(parts) >= 2:
                label = f"{parts[2] if len(parts) > 2 else 'Android'} - {ip}:{parts[1]}"
                if label not in self.phones:
                    self.phones[label] = f"http://{ip}:{parts[1]}/"
                    self.root.after(0, self.refresh_list)

    def refresh_list(self):
        self.combo["values"] = list(self.phones)
        if not self.combo.get():
            self.combo.current(0)

    def connect(self):
        self.disconnect()
        sel = self.combo.get().strip()
        url = self.phones.get(sel) or (sel if sel.startswith("http") else f"http://{sel.split(':')[0]}:8080/")
        self.receiver = Receiver(url, self.set_frame, lambda t: self.root.after(0, self.status.config, {"text": t}))
        self.receiver.start()

    def disconnect(self):
        if self.receiver:
            self.receiver.stop_flag = True
            self.receiver = None

    def rotate(self):
        self.rotation = (self.rotation + 90) % 360
        self.rot_btn.config(text=f"Rotar: {self.rotation}°")

    def transform(self, img):
        if self.mirror.get():
            img = cv2.flip(img, 1)
        rot = {90: cv2.ROTATE_90_CLOCKWISE, 180: cv2.ROTATE_180, 270: cv2.ROTATE_90_COUNTERCLOCKWISE}.get(self.rotation)
        return cv2.rotate(img, rot) if rot is not None else img

    def set_frame(self, img):
        self.latest = img
        self.frames += 1

    def vcam_loop(self):
        """Envia el ultimo cuadro a la camara virtual a ritmo constante; recrea la camara si cambia la resolucion."""
        while True:
            img = self.latest
            if img is None:
                time.sleep(0.05); continue
            img = self.transform(img)
            h, w = img.shape[:2]
            if self.cam is None or (self.cam.width, self.cam.height) != (w, h):
                if self.cam:
                    self.cam.close()
                try:
                    self.cam = pyvirtualcam.Camera(w, h, 30, fmt=pyvirtualcam.PixelFormat.BGR, backend="obs")
                except Exception as e:
                    self.root.after(0, self.status.config, {"text": f"No pude abrir la camara virtual de OBS: {e}"})
                    time.sleep(3); continue
            self.cam.send(img)
            self.cam.sleep_until_next_frame()

    def ui_tick(self):
        img = self.latest
        if img is not None:
            img = self.transform(img)
            h, w = img.shape[:2]
            s = min(640 / w, 480 / h)
            rgb = cv2.cvtColor(cv2.resize(img, (640, int(h * s))), cv2.COLOR_BGR2RGB)
            self.photo = ImageTk.PhotoImage(Image.fromarray(rgb))
            self.view.config(image=self.photo)
        self.root.after(33, self.ui_tick)
        if int(time.time() * 30) % 30 == 0 and img is not None and self.receiver:
            self.status.config(text=f"Transmitiendo {img.shape[1]}x{img.shape[0]} -> 'OBS Virtual Camera'")


if __name__ == "__main__":
    root = tk.Tk()
    App(root)
    root.mainloop()
