/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#include <android-base/logging.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/netlink.h>
#include <signal.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <sys/types.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

#include <chrono>
#include <cstring>
#include <map>
#include <mutex>
#include <string>
#include <thread>

#define LOG_TAG "dby_acc_pair"

static constexpr const char* kSocketName = "dby_acc_pair";
static constexpr const char* kThpDev = "/dev/input_mt_wrapper";
static constexpr const char* kStylusWakeupSysfs = "/sys/touchscreen/stylus_wakeup_ctrl";
static constexpr const char* kEasyWakeupSysfs = "/sys/touchscreen/easy_wakeup_gesture";

struct tp_callback_event {
    int event_class;
    int event_code;
    char extra_info[32];
};

#define INPUT_MT_IOCTL_CMD_GET_CALLBACK_EVENTS \
    _IOWR(0xBA, 0x07, struct tp_callback_event)
#define INPUT_MT_IOCTRL_CMD_SET_STYLUS3_CONNECT_STATUS \
    _IOWR(0xBB, 0x08, unsigned int)

struct TpEvent {
    int eventClass = 0;
    int eventCode = 0;
    std::string extraInfo;
};

static std::mutex g_mu;
static int g_client_fd = -1;
static std::string g_pending_pair;
static bool g_has_tp_param = false;
static TpEvent g_last_tp_param;
static std::map<int, TpEvent> g_last_freq;
static bool g_has_bright = false;
static TpEvent g_last_bright;

static bool isValidMac(const std::string& mac) {
    if (mac.size() != 17) return false;
    if (mac == "FF:FF:FF:FF:FF:FF" || mac == "ff:ff:ff:ff:ff:ff" ||
        mac == "00:00:00:00:00:00") {
        return false;
    }
    return mac[2] == ':' && mac[5] == ':' && mac[8] == ':' &&
           mac[11] == ':' && mac[14] == ':';
}

static std::string sanitizeExtra(const char* raw, size_t maxLen) {
    std::string out;
    out.reserve(maxLen);
    for (size_t i = 0; i < maxLen && raw[i] != '\0'; i++) {
        unsigned char c = static_cast<unsigned char>(raw[i]);
        if (c >= 0x21 && c <= 0x7e) {
            out.push_back(static_cast<char>(c));
        }
    }
    return out;
}

static void sendLineLocked(const std::string& line) {
    if (g_client_fd < 0) return;
    std::string msg = line;
    if (msg.empty() || msg.back() != '\n') msg.push_back('\n');
    ssize_t n = send(g_client_fd, msg.data(), msg.size(), MSG_NOSIGNAL);
    if (n < 0) {
        PLOG(WARNING) << "send() to client failed, closing fd";
        close(g_client_fd);
        g_client_fd = -1;
    }
}

static std::string formatTpEvent(const TpEvent& ev) {
    return "TP_EVENT " + std::to_string(ev.eventClass) + " " +
           std::to_string(ev.eventCode) + " " + ev.extraInfo;
}

static void setStylusStatus(unsigned int val) {
    int fd = open(kThpDev, O_RDWR | O_CLOEXEC);
    if (fd < 0) {
        PLOG(ERROR) << "open(" << kThpDev << ") failed";
    } else {
        unsigned int arg = val;
        if (ioctl(fd, INPUT_MT_IOCTRL_CMD_SET_STYLUS3_CONNECT_STATUS, &arg) < 0) {
            PLOG(ERROR) << "SET_STYLUS3_CONNECT_STATUS(" << val << ") failed";
        } else {
            LOG(INFO) << "SET_STYLUS3_CONNECT_STATUS(" << val << ") OK";
        }
        close(fd);
    }

    int sfd = open(kStylusWakeupSysfs, O_WRONLY | O_CLOEXEC);
    if (sfd < 0) {
        PLOG(WARNING) << "open(" << kStylusWakeupSysfs << ") failed";
    } else {
        const char* wakeupVal = (val != 0) ? "3\n" : "0\n";
        ssize_t w = write(sfd, wakeupVal, strlen(wakeupVal));
        if (w < 0) {
            PLOG(WARNING) << "write(" << kStylusWakeupSysfs << ") failed";
        } else {
            LOG(INFO) << "stylus_wakeup_ctrl set to " << ((val != 0) ? "3" : "0");
        }
        close(sfd);
    }
}

// Bit 0 of the gesture mask is double tap; 0 lets the panel power off in suspend.
static void setDoubleTapToWake(bool enable) {
    int fd = open(kEasyWakeupSysfs, O_WRONLY | O_CLOEXEC);
    if (fd < 0) {
        PLOG(ERROR) << "open(" << kEasyWakeupSysfs << ") failed";
        return;
    }
    if (write(fd, enable ? "1\n" : "0\n", 2) < 0) {
        PLOG(ERROR) << "write(" << kEasyWakeupSysfs << ") failed";
    } else {
        LOG(INFO) << "Double tap to wake " << (enable ? "on" : "off");
    }
    close(fd);
}

static void ueventThread() {
    int fd = socket(AF_NETLINK, SOCK_DGRAM | SOCK_CLOEXEC, NETLINK_KOBJECT_UEVENT);
    if (fd < 0) {
        PLOG(ERROR) << "socket(NETLINK_KOBJECT_UEVENT) failed";
        return;
    }

    int rcvbuf = 256 * 1024;
    setsockopt(fd, SOL_SOCKET, SO_RCVBUF, &rcvbuf, sizeof(rcvbuf));

    struct sockaddr_nl addr;
    memset(&addr, 0, sizeof(addr));
    addr.nl_family = AF_NETLINK;
    addr.nl_pid = getpid();
    addr.nl_groups = 1;

    if (bind(fd, reinterpret_cast<struct sockaddr*>(&addr), sizeof(addr)) < 0) {
        PLOG(ERROR) << "bind(NETLINK_KOBJECT_UEVENT) failed";
        close(fd);
        return;
    }

    LOG(INFO) << "Listening for wireless accessory uevents (M-Pencil / Keyboard)";

    char buf[8192];
    std::string lastMac;
    time_t lastDispatch = 0;

    while (true) {
        ssize_t n = recv(fd, buf, sizeof(buf) - 1, 0);
        if (n <= 0) continue;
        buf[n] = '\0';

        std::string devno, state, mac, model, submodel, version, business;
        bool hasAcc = false;

        ssize_t i = 0;
        while (i < n) {
            std::string kv(buf + i);
            i += static_cast<ssize_t>(kv.size()) + 1;

            if (kv.rfind("DEVICENO=", 0) == 0) {
                devno = kv.substr(9);
                hasAcc = true;
            } else if (kv.rfind("DEVICESTATE=", 0) == 0) {
                state = kv.substr(12);
                hasAcc = true;
            } else if (kv.rfind("DEVICEMAC=", 0) == 0) {
                mac = kv.substr(10);
                hasAcc = true;
            } else if (kv.rfind("DEVICEMODELID=", 0) == 0) {
                model = kv.substr(14);
                hasAcc = true;
            } else if (kv.rfind("DEVICESUBMODELID=", 0) == 0) {
                submodel = kv.substr(17);
            } else if (kv.rfind("DEVICEVERSION=", 0) == 0) {
                version = kv.substr(14);
            } else if (kv.rfind("DEVICEBUSINESS=", 0) == 0) {
                business = kv.substr(15);
            }
        }

        if (!hasAcc) continue;

        LOG(INFO) << "wltx uevent: devno=" << devno << " state=" << state
                  << " mac=" << mac << " model=" << model
                  << " sub=" << submodel << " ver=" << version
                  << " biz=" << business;

        if (state == "CONNECTED" && isValidMac(mac)) {
            time_t now = time(nullptr);
            if (mac != lastMac || (now - lastDispatch) >= 5) {
                lastMac = mac;
                lastDispatch = now;
                std::string cmd = "PAIR " + mac + " " +
                                  (model.empty() ? "-" : model) + " " +
                                  (devno.empty() ? "-" : devno);
                std::lock_guard<std::mutex> lock(g_mu);
                if (g_client_fd >= 0) {
                    sendLineLocked(cmd);
                    LOG(INFO) << "Sent to client: " << cmd;
                } else {
                    g_pending_pair = cmd;
                    LOG(INFO) << "No client connected; queued: " << cmd;
                }
            }
        }
    }
}

static void thpCallbackThread() {
    LOG(INFO) << "Starting THP callback event thread on " << kThpDev;
    int fd = -1;
    std::string lastKey;
    auto lastSent = std::chrono::steady_clock::now() - std::chrono::seconds(10);

    while (true) {
        if (fd < 0) {
            fd = open(kThpDev, O_RDWR | O_CLOEXEC);
            if (fd < 0) {
                PLOG(WARNING) << "open(" << kThpDev << ") failed, retrying";
                std::this_thread::sleep_for(std::chrono::seconds(2));
                continue;
            }
        }

        struct tp_callback_event raw;
        memset(&raw, 0, sizeof(raw));
        int ret = ioctl(fd, INPUT_MT_IOCTL_CMD_GET_CALLBACK_EVENTS, &raw);
        if (ret < 0) {
            if (errno == EINTR) continue;
            PLOG(WARNING) << "GET_CALLBACK_EVENTS failed, reopening";
            close(fd);
            fd = -1;
            std::this_thread::sleep_for(std::chrono::milliseconds(500));
            continue;
        }

        TpEvent ev;
        ev.eventClass = raw.event_class;
        ev.eventCode = raw.event_code;
        if (ev.eventClass != 1 && ev.eventClass != 2 && ev.eventClass != 3) {
            LOG(VERBOSE) << "Ignoring unsupported THP callback class=" << ev.eventClass
                         << " code=" << ev.eventCode;
            continue;
        }
        ev.extraInfo = sanitizeExtra(raw.extra_info, sizeof(raw.extra_info));
        if (ev.extraInfo.empty()) ev.extraInfo = "-";

        std::string key = formatTpEvent(ev);
        auto now = std::chrono::steady_clock::now();
        bool dedup = (key == lastKey) &&
                     (std::chrono::duration_cast<std::chrono::milliseconds>(now - lastSent).count() < 200);
        if (dedup) {
            continue;
        }
        lastKey = key;
        lastSent = now;

        LOG(INFO) << "THP callback: " << key;
        {
            std::lock_guard<std::mutex> lock(g_mu);
            if (ev.eventClass == 2) {
                g_has_tp_param = true;
                g_last_tp_param = ev;
            } else if (ev.eventClass == 1) {
                g_last_freq[ev.eventCode] = ev;
            } else if (ev.eventClass == 3) {
                g_has_bright = true;
                g_last_bright = ev;
            }
            sendLineLocked(key);
        }
    }
}

static void handleClient(int cfd) {
    {
        std::lock_guard<std::mutex> lock(g_mu);
        if (g_client_fd >= 0) {
            close(g_client_fd);
        }
        g_client_fd = cfd;
        LOG(INFO) << "Client connected (fd=" << cfd << ")";

        if (!g_pending_pair.empty()) {
            sendLineLocked(g_pending_pair);
            g_pending_pair.clear();
        }
        if (g_has_tp_param) {
            sendLineLocked(formatTpEvent(g_last_tp_param));
        }
        for (const auto& kv : g_last_freq) {
            sendLineLocked(formatTpEvent(kv.second));
        }
        if (g_has_bright) {
            sendLineLocked(formatTpEvent(g_last_bright));
        }
    }

    char buf[512];
    std::string accum;
    while (true) {
        ssize_t n = recv(cfd, buf, sizeof(buf) - 1, 0);
        if (n <= 0) {
            if (n < 0 && errno == EINTR) continue;
            break;
        }
        accum.append(buf, static_cast<size_t>(n));
        size_t pos;
        while ((pos = accum.find('\n')) != std::string::npos) {
            std::string line = accum.substr(0, pos);
            accum.erase(0, pos + 1);
            if (!line.empty() && line.back() == '\r') line.pop_back();
            if (line.empty()) continue;

            LOG(INFO) << "Client cmd: " << line;
            if (line.rfind("STYLUS ", 0) == 0) {
                unsigned int val = static_cast<unsigned int>(strtoul(line.c_str() + 7, nullptr, 0));
                setStylusStatus(val);
            } else if (line.rfind("DT2W ", 0) == 0) {
                setDoubleTapToWake(line.substr(5) == "1");
            }
        }
    }

    std::lock_guard<std::mutex> lock(g_mu);
    if (g_client_fd == cfd) {
        close(g_client_fd);
        g_client_fd = -1;
    }
    LOG(INFO) << "Client disconnected";
}

int main() {
    signal(SIGPIPE, SIG_IGN);

    std::thread(ueventThread).detach();
    std::thread(thpCallbackThread).detach();

    int sfd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (sfd < 0) {
        PLOG(ERROR) << "socket(AF_UNIX) failed";
        return 1;
    }

    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    addr.sun_path[0] = '\0';
    size_t nameLen = strlen(kSocketName);
    memcpy(addr.sun_path + 1, kSocketName, nameLen);
    socklen_t addrLen = static_cast<socklen_t>(offsetof(struct sockaddr_un, sun_path) + 1 + nameLen);

    if (bind(sfd, reinterpret_cast<struct sockaddr*>(&addr), addrLen) < 0) {
        PLOG(ERROR) << "bind(abstract:" << kSocketName << ") failed";
        close(sfd);
        return 1;
    }

    if (listen(sfd, 2) < 0) {
        PLOG(ERROR) << "listen() failed";
        close(sfd);
        return 1;
    }

    LOG(INFO) << "IPC server listening on abstract:" << kSocketName;

    while (true) {
        int cfd = accept(sfd, nullptr, nullptr);
        if (cfd < 0) {
            if (errno == EINTR) continue;
            PLOG(WARNING) << "accept() failed";
            std::this_thread::sleep_for(std::chrono::milliseconds(200));
            continue;
        }

        struct ucred cred;
        socklen_t credLen = sizeof(cred);
        if (getsockopt(cfd, SOL_SOCKET, SO_PEERCRED, &cred, &credLen) == 0) {
            if (cred.uid != 0 && cred.uid != 1000) {
                LOG(WARNING) << "Rejecting unauthorized client uid=" << cred.uid;
                close(cfd);
                continue;
            }
        }

        handleClient(cfd);
    }

    close(sfd);
    return 0;
}
