from fastapi import FastAPI, HTTPException
from pydantic import BaseModel
from pymongo import MongoClient
import time
from datetime import datetime
import threading
import os
import math
import csv
from collections import deque
import cv2
import mediapipe as mp

app = FastAPI(title="Sleepless Core AI API")

# --- MONGODB BAĞLANTISI ---
MONGO_URI = "mongodb+srv://mhmtsrts49_db_user:zjjTinyaRThhfHpE@mehmetproje.qg4axfl.mongodb.net/?retryWrites=true&w=majority&authSource=admin"
client = MongoClient(MONGO_URI)
db = client["SleeplessDB"]
users_collection = db["Users"]
logs_collection = db["DriverLogs"]

# --- GLOBAL YAPAY ZEKA DEĞİŞKENLERİ VE TELEMETRİSİ ---
# Android'in anlık sorguladığı ve kameranın sürekli beslediği ana sözlük
live_ai_metrics = {
    "eye_status": "AÇIK",
    "yawn_status": "Negatif",
    "head_status": "Normal",
    "risk_percentage": 0,
    "is_alert": False
}

# --- SENİN ORİJİNAL ÖLÇÜM PARAMETRELERİN VE BUFFER'LARIN ---
LEFT_EYE = [33, 160, 158, 133, 153, 144]
RIGHT_EYE = [362, 385, 387, 263, 373, 380]
LEFT_IRIS = [474, 475, 476, 477]
RIGHT_IRIS = [469, 470, 471, 472]
MOUTH = [13, 14, 78, 308]

EYE_THRESHOLD = 0.20
EYE_TIME_LIMIT = 2.5
HEAD_LVL1 = 25   
HEAD_LVL3 = 80   
HEAD_SIDE_LIMIT = 33    
HEAD_SIDE_TIME = 4.0    
PERCLOS_WINDOW = 60
YAWN_LIMIT = 2
YAWN_WINDOW = 60
LOG_INTERVAL = 1.0  

# Durum Değişkenleri
eye_closed_start = None
head_side_start = None
nose_ref_y = None
start_time = time.time()
last_log_time = 0
yawning = False  

perclos_buffer = deque()
yawn_times = deque()
global_alarm_level = 0

log_filename = f"sleep_log_{time.strftime('%Y%m%d_%H%M%S')}.csv"

# --- SENİN ORİJİNAL MATEMATİKSEL MATRİSLERİN ---
def dist(p1, p2):
    return math.hypot(p1[0]-p2[0], p1[1]-p2[1])

def eye_aspect_ratio(eye):
    v1 = dist(eye[1], eye[5])
    v2 = dist(eye[2], eye[4])
    h = dist(eye[0], eye[3])
    return (v1 + v2) / (2*h)

def gaze_ratio(iris, eye):
    left = eye[0]
    right = eye[3]
    width = dist(left, right)
    if width == 0: return 0
    iris_x = sum(p[0] for p in iris) / len(iris)
    return abs((iris_x - left[0]) / width - 0.5)

def mouth_aspect_ratio(m):
    v = dist(m[0], m[1])
    h = dist(m[2], m[3])
    return v / h if h != 0 else 0

def log_status(timestamp, ear, perclos, head_shift, gaze, yawn_count, alarm_level, reasons):
    file_exists = os.path.isfile(log_filename)
    with open(log_filename, "a", newline="") as f:
        writer = csv.writer(f)
        if not file_exists:
            writer.writerow(["timestamp","EAR","PERCLOS","HEAD_SHIFT","GAZE","YAWN_COUNT","ALARM_LEVEL","REASONS"])
        writer.writerow([timestamp, ear, perclos, head_shift, gaze, yawn_count, alarm_level, ";".join(reasons)])

# --- ARKA PLANDA ÇALIŞAN CANLI GÖRÜNTÜ İŞLEME MOTORU ---
def run_camera_ai_engine():
    global eye_closed_start, head_side_start, nose_ref_y, yawning, last_log_time, global_alarm_level, live_ai_metrics
    
    mp_face_mesh = mp.solutions.face_mesh
    face_mesh = mp_face_mesh.FaceMesh(
        max_num_faces=1,
        refine_landmarks=True,
        min_detection_confidence=0.5,
        min_tracking_confidence=0.5
    )
    
    cap = cv2.VideoCapture(0, cv2.CAP_DSHOW)
    
    while True:
        ret, frame = cap.read()
        if not ret:
            global_alarm_level = 3
            live_ai_metrics["face_detected"] = False
            live_ai_metrics["head_status"] = "KAMERA SINYAL YOK!"
            live_ai_metrics["is_alert"] = True
            live_ai_metrics["risk_percentage"] = 100
            continue

        frame = cv2.flip(frame, 1)
        h, w, _ = frame.shape
        rgb = cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)
        result = face_mesh.process(rgb)

        alarm_level = 0
        reasons = []
        
        # Varsayılan Değerler (Çökme Önleyici)
        ear = 0.30
        perclos = 0.0
        head_shift = 0
        gaze = 0.0

        if not result.multi_face_landmarks:
            alarm_level = 3
            reasons.append("YUZ KAYIP")
            
            # Canlı telemetriyi güncelle
            live_ai_metrics["eye_status"] = "Yüz Yok"
            live_ai_metrics["yawn_status"] = "Yüz Yok"
            live_ai_metrics["head_status"] = "YÜZ EKRANDA YOK!"
            live_ai_metrics["risk_percentage"] = 100
            live_ai_metrics["is_alert"] = True
        else:
            face = result.multi_face_landmarks[0]

            for lm in face.landmark:
                cv2.circle(frame, (int(lm.x*w), int(lm.y*h)), 1, (0,255,0), -1)

            # Sol ve Sağ Göz Koordinatları & EAR Hesaplama
            left_eye = [(int(face.landmark[i].x*w), int(face.landmark[i].y*h)) for i in LEFT_EYE]
            right_eye = [(int(face.landmark[i].x*w), int(face.landmark[i].y*h)) for i in RIGHT_EYE]
            ear = (eye_aspect_ratio(left_eye) + eye_aspect_ratio(right_eye)) / 2

            eye_closed = ear < EYE_THRESHOLD
            perclos_buffer.append((time.time(), 1 if eye_closed else 0))

            if eye_closed:
                if eye_closed_start is None:
                    eye_closed_start = time.time()
                eye_time = time.time() - eye_closed_start
                live_ai_metrics["eye_status"] = "KAPALI"
            else:
                eye_closed_start = None
                eye_time = 0
                live_ai_metrics["eye_status"] = "AÇIK"

            # Kafa Dikey Pozisyon (Kafa Öne Düşük)
            nose_y = face.landmark[1].y * h
            if nose_ref_y is None and time.time() - start_time > 2:
                nose_ref_y = nose_y

            head_shift = nose_y - nose_ref_y if nose_ref_y else 0

            # Kafa Öne Eğilme Kontrolü (Senin Kuralların)
            if abs(head_shift) > HEAD_LVL3:
                alarm_level = 3
                reasons.append(f"KAFA ASIRI ({int(head_shift)}px)")
                live_ai_metrics["head_status"] = "Kafa Öne Düşük!"
            elif abs(head_shift) > HEAD_LVL1:
                reasons.append(f"KAFA HAREKETI ({int(head_shift)}px)")
                live_ai_metrics["head_status"] = "Hafif Eğik"
            else:
                live_ai_metrics["head_status"] = "Normal"

            # Kafa Yatay Pozisyon (Kafa Yanlara Çevrildi)
            nose_x = face.landmark[1].x * w
            if nose_x < w/2 - HEAD_SIDE_LIMIT or nose_x > w/2 + HEAD_SIDE_LIMIT:
                if head_side_start is None:
                    head_side_start = time.time()
                elif time.time() - head_side_start > HEAD_SIDE_TIME:
                    alarm_level = max(alarm_level, 3)
                    reasons.append("KAFA YANLARA CEVRILDI")
                    live_ai_metrics["head_status"] = "Kafa Yana Dönük!"
            else:
                head_side_start = None

            # Bakış (Gaze) Analizi
            left_iris = [(int(face.landmark[i].x*w), int(face.landmark[i].y*h)) for i in LEFT_IRIS]
            right_iris = [(int(face.landmark[i].x*w), int(face.landmark[i].y*h)) for i in RIGHT_IRIS]
            gaze = (gaze_ratio(left_iris, left_eye) + gaze_ratio(right_iris, right_eye)) / 2

            # Ağız ve Esneme (MAR) Analizi
            mouth = [(int(face.landmark[i].x*w), int(face.landmark[i].y*h)) for i in MOUTH]
            mar = mouth_aspect_ratio(mouth)
            if mar > 0.75:
                if not yawning:
                    yawn_times.append(time.time())
                    yawning = True
                live_ai_metrics["yawn_status"] = "Esniyor"
            else:
                yawning = False
                live_ai_metrics["yawn_status"] = "Negatif"

            while yawn_times and time.time() - yawn_times[0] > YAWN_WINDOW:
                yawn_times.popleft()

            if len(yawn_times) > YAWN_LIMIT:
                alarm_level = max(alarm_level, 2)
                reasons.append("ESNEME FAZLA")

            if eye_time > EYE_TIME_LIMIT:
                alarm_level = max(alarm_level, 2)
                reasons.append("GOZLER KAPALI")

            # PERCLOS Hesaplama
            while perclos_buffer and time.time() - perclos_buffer[0][0] > PERCLOS_WINDOW:
                perclos_buffer.popleft()

            perclos = sum(v for _, v in perclos_buffer) / len(perclos_buffer) if perclos_buffer else 0
            if perclos > 0.30:
                alarm_level = 3
                reasons.append("PERCLOS KRITIK")

            # Risk Yüzdesi Hesaplama (Senin kurallarına göre dinamik)
            calculated_risk = int(perclos * 100)
            if alarm_level == 3: calculated_risk = max(calculated_risk, 95)
            elif alarm_level == 2: calculated_risk = max(calculated_risk, 65)
            elif alarm_level == 1: calculated_risk = max(calculated_risk, 35)
            
            live_ai_metrics["risk_percentage"] = min(100, calculated_risk)
            live_ai_metrics["is_alert"] = True if alarm_level >= 2 else False

            # Ekrana Yazı Yazma (Orijinal Tasarımın)
            cv2.putText(frame, f"EAR: {ear:.2f}", (20,30), cv2.FONT_HERSHEY_SIMPLEX,0.7,(255,255,255),2)
            cv2.putText(frame, f"PERCLOS: %{int(perclos*100)}", (20,60), cv2.FONT_HERSHEY_SIMPLEX,0.7,(0,255,255),2)
            cv2.putText(frame, f"HEAD SHIFT: {int(head_shift)} px", (20,90), cv2.FONT_HERSHEY_SIMPLEX,0.7,(255,255,255),2)
            cv2.putText(frame, f"GAZE: {gaze:.2f}", (20,120), cv2.FONT_HERSHEY_SIMPLEX,0.7,(255,255,255),2)
            cv2.putText(frame, f"YAWN(1dk): {len(yawn_times)}", (20,150), cv2.FONT_HERSHEY_SIMPLEX,0.7,(255,255,255),2)

        y0 = 30
        for r in reasons:
            cv2.putText(frame, r, (w-380, y0), cv2.FONT_HERSHEY_SIMPLEX, 0.8, (0,0,255), 2)
            y0 += 30

        global_alarm_level = alarm_level

        # CSV Dosyasına Kaydetme Motoru
        now_time = time.time()
        if now_time - last_log_time > LOG_INTERVAL:
            log_status(
                timestamp = time.strftime("%Y-%m-%d %H:%M:%S"),
                ear = ear,
                perclos = perclos,
                head_shift = head_shift,
                gaze = gaze,
                yawn_count = len(yawn_times),
                alarm_level = alarm_level,
                reasons = reasons
            )
            
            # MongoDB'ye kalıcı log kaydetme (Sürüş Özeti Ekranı Veri Çekebilsin Diye)
            if alarm_level >= 2:
                try:
                    logs_collection.insert_one({
                        "username": "Mehmet", # Android'den gelen dinamik yapıya bağlanabilir
                        "event": ";".join(reasons) if reasons else "Kritik Seviye",
                        "timestamp": int(time.time() * 1000)
                    })
                except Exception as mongo_err:
                    print(f"MongoDB Log Hatası: {mongo_err}")
                    
            last_log_time = now_time

        cv2.imshow("SLEEPLESS AI CORE", frame)
        if cv2.waitKey(1) & 0xFF == 27: # ESC ile kapanır
            break

    cap.release()
    cv2.destroyAllWindows()

# Görüntü işleme iş parçacığını (Thread) güvenli olarak arka planda başlat
threading.Thread(target=run_camera_ai_engine, daemon=True).start()

# --- STANDART MOBİL AUTH ENDPOINTLERİ ---
class UserAuth(BaseModel):
    username: str
    password: str

@app.post("/api/auth/register")
def register(user: UserAuth):
    username = user.username.strip()
    if users_collection.find_one({"username": username}):
        return {"success": False, "message": "Bu kullanıcı adı zaten alınmış!"}
    users_collection.insert_one({"username": username, "password": user.password.strip(), "createdAt": int(time.time() * 1000)})
    return {"success": True, "message": "Kayıt başarıyla tamamlandı!"}

@app.post("/api/auth/login")
def login(user: UserAuth):
    if users_collection.find_one({"username": user.username.strip(), "password": user.password.strip()}):
        return {"success": True, "message": "Giriş başarılı!"}
    return {"success": False, "message": "Hatalı kullanıcı adı veya şifre!"}

# --- SÜRÜŞ ÖZETİ ENDPOINT'I (Boş Kalan Ekranı Dolduran Yer) ---
@app.get("/api/driver/stats/{username}")
def get_driver_stats(username: str):
    username = username.strip()
    total_alerts = logs_collection.count_documents({"username": username})
    last_log = logs_collection.find_one({"username": username}, sort=[("timestamp", -1)])
    
    if last_log and "timestamp" in last_log:
        ts = last_log["timestamp"] / 1000.0
        last_alert = datetime.fromtimestamp(ts).strftime('%Y-%m-%d %H:%M')
    else:
        last_alert = "İhlal Tespit Edilmedi"

    user_data = users_collection.find_one({"username": username})
    if user_data and "createdAt" in user_data:
        created_ts = user_data["createdAt"] / 1000.0
        hours_passed = int((time.time() - created_ts) / 3600)
        safe_drive_hours = max(1, hours_passed)
    else:
        safe_drive_hours = 1

    return {
        "success": True,
        "total_alerts": total_alerts,
        "safe_drive_hours": safe_drive_hours,
        "last_alert": last_alert
    }

# --- CANLI TELEMETRİ ENDPOINT'I (Android'in Durmadan İstek Attığı Yer) ---
@app.get("/api/auth/live-status")
async def get_live_status():
    return {
        "eye_status": live_ai_metrics["eye_status"],
        "yawn_status": live_ai_metrics["yawn_status"],
        "head_status": live_ai_metrics["head_status"],
        "risk_percentage": live_ai_metrics["risk_percentage"],
        "is_alert": live_ai_metrics["is_alert"]
    }