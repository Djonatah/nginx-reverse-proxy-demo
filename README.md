# Nginx Reverse Proxy Demo

A Docker-based reverse proxy infrastructure with a firewall entry point and internal reverse proxy, routing traffic to two Spring Boot applications.


## Quick Start

### Prerequisites

- Docker and Docker Compose installed
- Port 80 available on host machine

### Running the Project

```bash
# Clone the repository
git clone <repo-url>
cd nginx-reverse-proxy

# Build and start all services
docker-compose up --build

# Verify all services are running
docker ps

# Test the setup (use a browser, curl is blocked)
# Browser: http://localhost/              # → application1
# Browser: http://localhost/api/          # → application2 (if accessing from host)
# curl: http://localhost/                 # → 403 Forbidden (blocked by firewall)
```

### Viewing Logs

```bash
tail -f logs/firewall/access.log
tail -f logs/firewall/error.log
tail -f logs/firewall/firewall-access.log
tail -f logs/firewall/firewall-error.log
tail -f logs/proxy/access.log
tail -f logs/proxy/error.log
```

### Stopping the Project

```bash
# Stop all services
docker-compose down

# Stop and remove volumes
docker-compose down -v
```

## Architecture Overview

This project implements a **two-tier nginx architecture** with a firewall/entry point layer and an internal reverse proxy layer.

```
┌─────────────────────────────────────────────────────────────────┐
│                        Host Machine                             │
│                    (Browser/Client at                           │
│                      127.0.0.1:80)                              │
└────────────────────────┬────────────────────────────────────────┘
                         │
                         ▼
┌─────────────────────────────────────────────────────────────────┐
│              Docker Network (172.25.0.0/16)                     │
│                                                                 │
│  ┌─────────────────────────────────────────────────────────┐    │
│  │  Docker Gateway (172.25.0.1)                            │    │
│  │  ├─ Receives host traffic                               │    │
│  │  └─ Routes to firewall on port 80                       │    │
│  └─────────────────────────────────────────────────────────┘    │
│                         │                                       │
│                         ▼                                       │
│  ┌─────────────────────────────────────────────────────────┐    │
│  │  nginx-firewall (172.25.0.2:80)                         │    │
│  │  ├─ Security headers                                    │    │ 
│  │  ├─ User agent filtering (blocks curl, bots)            │    │
│  │  ├─ Blocks sensitive paths (/admin, /config, etc)       │    │
│  │  └─ Forwards to nginx-proxy with X-Forwarded-* headers  │    │
│  └─────────────────────────────────────────────────────────┘    │
│                         │                                       │
│                         ▼                                       │
│  ┌─────────────────────────────────────────────────────────┐    │
│  │  nginx-proxy (172.25.0.3:80)                            │    │
│  │  ├─ Trusts X-Forwarded-For only from firewall           │    │
│  │  ├─ Routes / → application1 (all IPs)                   │    │
│  │  ├─ Routes /api → application2 (restricted IPs)         │    │
│  │  └─ IP validation and access control                    │    │
│  └─────────────────────────────────────────────────────────┘    │
│            │                              │                     │
│            ▼                              ▼                     │
│  ┌──────────────────────┐      ┌──────────────────────┐         │
│  │ application1         │      │ application2         │         │
│  │ (172.25.0.4:8081)    │      │ (172.25.0.5:8082)    │         │
│  │ Spring Boot App      │      │ Spring Boot App      │         │
│  │                      │      │                      │         │
│  │ GET / → returns      │      │ GET / → returns      │         │
│  │ app info, IP details │      │ app info, IP details │         │
│  └──────────────────────┘      └──────────────────────┘         │
│                                                                 │
└─────────────────────────────────────────────────────────────────┘
```

## Network Configuration

### Fixed IP Allocation

```
172.25.0.1  → Docker Gateway (host machine entry point)
172.25.0.2  → nginx-firewall (firewall/entry point, port 80)
172.25.0.3  → nginx-proxy (internal reverse proxy)
172.25.0.4  → application1 (Spring Boot, port 8081)
172.25.0.5  → application2 (Spring Boot, port 8082)
```

### Network Subnet

- **Subnet**: `172.25.0.0/16`
- **Driver**: Bridge
- **Scope**: Custom bridge network shared by all services

## Services

### 1. nginx-firewall (Entry Point)

**Role**: First layer of defense and entry point

**Location**: Port 80 (exposed to host)

**Features**:
- Security headers
  - X-Frame-Options: SAMEORIGIN
  - X-Content-Type-Options: nosniff
  - X-XSS-Protection: 1; mode=block
  - Referrer-Policy: strict-origin-when-cross-origin
- Blocks suspicious user agents (bots, crawlers, curl, wget, etc.)
- Blocks empty User-Agent headers
- Blocks access to sensitive paths: `/admin`, `/config`, `/internal`
- Allows browser requests with proper User-Agent headers
- Sets proxy headers with real IP information
- Health check endpoint: `/health`

**Logs**: `logs/firewall/access.log` and `logs/firewall/error.log`

### 2. nginx-proxy (Internal Reverse Proxy)

**Role**: Internal routing and IP validation

**Location**: Internal (not exposed to host)

**Features**:
- Trusts X-Forwarded-For header ONLY from firewall (172.25.0.2)
- Routes `/` to application1 (all IPs allowed)
- Routes `/api/` to application2 (IP restricted)
- IP restrictions for `/api`:
  - Allows: 127.0.0.1 (localhost)
  - Allows: ::1 (IPv6 localhost)
  - Allows: 172.25.0.1 (Docker gateway = host machine)
  - Denies: All other IPs
- Redirects denied access (403) to root `/`
- Extracts real client IP from X-Forwarded-For
- Passes real IP to backend applications
- Health check endpoint: `/health`

**Logs**: `logs/proxy/access.log` and `logs/proxy/error.log`

### 3. application1 (Spring Boot)

**Role**: Default public application accessible to all IPs

**Endpoint**: `GET /` (accessed via `http://localhost/`)

**Default Response**: This is the default response when:
- Accessing the root path `/`
- Browser makes requests to `/api/` but is denied access
- Any request is denied by firewall or proxy

**Query Parameters**:
- `name` (optional): If provided, displays "Name: <value>" in response

### 4. application2 (Spring Boot)

**Role**: Restricted application accessible only from host machine

**Endpoint**: `GET /` (accessed via `http://localhost/api/`)

**Query Parameters**:
- `name` (optional): If provided, displays "Name: <value>" in response

**Access Control**:
- Only accessible from host machine (Docker gateway 172.25.0.1)
- Denies requests from restricted IPs with 403 Forbidden
- Denied requests are redirected to `/` by the proxy, returning application1 response
- This means when access is denied, users see application1 (the default) instead of an error

## Expected Behaviors

### Browser Access (Successful)

Requests from web browsers are allowed through the firewall.

```bash
# Browser access to application1 (default/public)
# Use your browser: http://localhost/
# Response:
# Application 1 is running 
# Client IP: 172.25.0.1
# Forwarded IP: 172.25.0.1

# With name parameter in browser
# http://localhost/?name=John
# Response:
# Application 1 is running 
# Client IP: 172.25.0.1
# Forwarded IP: 172.25.0.1
# Name: John
```

```bash
# Browser access to application2 via /api (host machine only)
# Use your browser: http://localhost/api/
# Response:
# Application 2 is running 
# Client IP: 172.25.0.1
# Forwarded IP: 172.25.0.1

# With name parameter
# http://localhost/api/?name=Jane
# Response:
# Application 2 is running 
# Client IP: 172.25.0.1
# Forwarded IP: 172.25.0.1
# Name: Jane
```

### Curl/CLI Requests (Blocked)

Curl and other CLI tools are blocked by the firewall due to their User-Agent headers.

```bash
# Curl requests are BLOCKED by firewall
curl http://localhost/
# Response: 403 Forbidden (blocked by user agent filter)

curl http://localhost/api/
# Response: 403 Forbidden (blocked by user agent filter)

# Curl with custom User-Agent matching browser headers would be allowed,
# but standard curl is blocked
```

### Denied Access to /api from Non-Host IPs

If the /api endpoint is accessed from a non-allowed IP (not the host machine):

```bash
# Attempt to access /api from restricted IP
# Result: 301 Redirect to / (application1)
# The response shows Application 1 instead of Application 2
```

This ensures the /api endpoint is only accessible from your host machine.


## Modifying Nginx Configuration

- Firewall config: `nginx-firewall.conf`
- Proxy config: `nginx-proxy.conf`

After modifying, restart with:
```bash
docker-compose restart
```

## Troubleshooting

### Cannot access applications

1. Verify all containers are running: `docker ps`
2. Check firewall logs: `docker-compose logs nginx-firewall`
3. Check proxy logs: `docker-compose logs nginx-proxy`
4. Verify port 80 is available: `lsof -i :80`

### IP showing incorrectly in responses

1. Check firewall is setting X-Forwarded-For header
2. Verify proxy trusts firewall's IP (172.25.0.2)
3. Check access logs for the actual IPs being used

### /api endpoint showing app1 instead of app2

This is expected behavior. When the /api endpoint is accessed from a non-allowed IP:

1. The request is initially denied (403 Forbidden)
2. The nginx-proxy redirects the denied request to `/` (root)
3. You see application1 response instead of application2

To access application2:
1. Verify you're accessing from the host machine (not from another container)
2. Ensure the request originates from Docker gateway (172.25.0.1)
3. Check proxy logs to confirm: `docker-compose logs nginx-proxy`

### Curl requests returning 403

Curl and other CLI tools are intentionally blocked by the firewall. 

To test the API:
1. Use a web browser: `http://localhost/`
2. Use API clients with proper User-Agent (Postman, Thunder Client, etc.)
3. Or modify the firewall rules to allow specific User-Agents if needed

The firewall blocks: curl, wget, python, bot, crawler, spider, and empty User-Agent

## Project Structure

```
nginx-reverse-proxy/
├── README.md                          # This file
├── docker-compose.yml                 # Docker services and network config
├── nginx-firewall.conf                # Firewall nginx configuration
├── nginx-proxy.conf                   # Reverse proxy nginx configuration
├── logs/                              # Log files
│   ├── firewall/                      # Firewall access/error logs
│   └── proxy/                         # Proxy access/error logs
├── app1/                              # Application 1 (Spring Boot)
│   ├── Dockerfile                     # Multi-stage build
│   ├── pom.xml                        # Maven configuration
│   ├── src/
│   │   ├── main/java/com/example/api1/demo/
│   │   │   ├── App1.java              # Main application class
│   │   │   └── routes/
│   │   │       └── Controller.java    # Request handler
│   │   └── resources/
│   │       └── application.properties # Server configuration
│   └── ...
└── app2/                              # Application 2 (Spring Boot)
    ├── Dockerfile                     # Multi-stage build
    ├── pom.xml                        # Maven configuration
    ├── src/
    │   ├── main/java/com/example/api2/demo/
    │   │   ├── App2.java              # Main application class
    │   │   └── routes/
    │   │       └── Controller.java    # Request handler
    │   └── resources/
    │       └── application.properties # Server configuration
    └── ...
```

## License

MIT
