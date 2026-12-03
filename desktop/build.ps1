# Crea dist\PhoneCam.exe (requiere Python 3.10+)
python -m pip install -r requirements.txt
python -m PyInstaller --noconfirm --onefile --windowed --name PhoneCam phonecam.py
