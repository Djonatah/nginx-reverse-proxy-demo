# Nginx Reverse Proxy with Two-Tier Architecture

A Docker-based reverse proxy infrastructure with a firewall entry point and internal reverse proxy, routing traffic to two Spring Boot applications.

## Architecture Overview

This project implements a **two-tier nginx architecture** with a firewall/entry point layer and an internal reverse proxy layer.

```
┌─────────────────────────────────────────────────────────────────┐
│                        Host Machine                              │
│                    (Browser/Client at                            │
│                      127.0.0.1:80)                               │
└────────────────────────┬────────────────────────────────────────┘
                         │
                         ▼
┌─────────────────────────────────────────────────────────────────┐
│              Docker Network (172.25.0.0/16)                      │
│                                                                  │
│  ┌─────────────────────────────────────────────────────────┐   │
│  │  Docker Gateway (172.25.0.1)                            │   │
│  │  ├─ Receives host traffic                               │   │
│  │  └─ Routes to firewall on port 80                       │   │
│  └─────────────────────────────────────────────────────────┘   │
│                         │                                        │
│                         ▼                                        │
│  ┌─────────────────────────────────────────────────────────┐   │
│  │  nginx-firewall (172.25.0.2:80)                         │   │
│  │  ├─ Rate limiting                                       │   │
│  │  ├─ Security headers                                    │   │
│  │  ├─ User agent filtering                                │   │
│  │  ├─ Blocks sensitive paths (/admin, /config, etc)      │   │
│  │  └─ Forwards to nginx-proxy with X-Forwarded-* headers  │   │
│  └─────────────────────────────────────────────────────────┘   │
│                         │                                        │
│                         ▼                                        │
│  ┌─────────────────────────────────────────────────────────┐   │
│  │  nginx-proxy (172.25.0.3:80)                            │   │
│  │  ├─ Trusts X-Forwarded-For only from firewall          │   │
│  │  ├─ Routes / → application1 (all IPs)                  │   │
│  │  ├─ Routes /api → application2 (restricted IPs)        │   │
│  │  └─ IP validation and access control                    │   │
│  └─────────────────────────────────────────────────────────┘   │
│            │                              │                     │
│            ▼                              ▼                     │
│  ┌──────────────────────┐      ┌──────────────────────┐        │
│  │ application1         │      │ application2         │        │
│  │ (172.25.0.4:8081)   │      │ (172.25.0.5:8082)   │        │
│  │ Spring Boot App      │      │ Spring Boot App      │        │
│  │                      │      │                      │        │
│  │ GET / → returns      │      │ GET / → returns      │        │
│  │ app info, IP details │      │ app info, IP details │        │
│  └──────────────────────┘      └──────────────────────┘        │
│                                                                  │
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
- Rate limiting
  - General endpoints: 50 requests/second
  - API endpoints: 10 requests/second
- Security headers
  - X-Frame-Options: SAMEORIGIN
  - X-Content-Type-Options: nosniff
  - X-XSS-Protection: 1; mode=block
  - Referrer-Policy: strict-origin-when-cross-origin
- Blocks suspicious user agents (bots, crawlers, etc.)
- Blocks empty User-Agent headers
- Blocks access to sensitive paths: `/admin`, `/config`, `/internal`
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

**Role**: Public application accessible to all IPs

**Port**: 8081 (internal only, accessible via nginx)

**Endpoint**: `GET /` (accessed via `http://localhost/`)

**Response Format**:
```
Application 1 is running 
Client IP: <real_client_ip>
Forwarded IP: <x-forwarded-for_header>
<optional_name_parameter>
```

**Query Parameters**:
- `name` (optional): If provided, displays "Name: <value>" in response

### 4. application2 (Spring Boot)

**Role**: Restricted application accessible only to host machine

**Port**: 8082 (internal only, accessible via nginx)

**Endpoint**: `GET /` (accessed via `http://localhost/api/`)

**Response Format**:
```
Application 2 is running 
Client IP: <real_client_ip>
Forwarded IP: <x-forwarded-for_header>
<optional_name_parameter>
```

**Query Parameters**:
- `name` (optional): If provided, displays "Name: <value>" in response

**Access Control**:
- Only accessible from host machine (Docker gateway 172.25.0.1)
- Attempts from other IPs are redirected to `/` (application1)

## Expected Behaviors

### Successful Access from Host Browser

```bash
# Access application1 (public)
curl http://localhost/
# Response:
# Application 1 is running 
# Client IP: 172.25.0.1
# Forwarded IP: 172.25.0.1

# With name parameter
curl http://localhost/?name=John
# Response:
# Application 1 is running 
# Client IP: 172.25.0.1
# Forwarded IP: 172.25.0.1
# Name: John
```

```bash
# Access application2 via /api (host machine only)
curl http://localhost/api/
# Response:
# Application 2 is running 
# Client IP: 172.25.0.1
# Forwarded IP: 172.25.0.1

# With name parameter
curl http://localhost/api/?name=Jane
# Response:
# Application 2 is running 
# Client IP: 172.25.0.1
# Forwarded IP: 172.25.0.1
# Name: Jane
```

### Denied Access (Attempts from non-host IPs)

If accessed from outside the Docker network (not from host machine):
```bash
# Attempt to access /api from non-allowed IP
# Result: 301 Redirect to / (application1)
```

### Health Checks

```bash
# Firewall health check
curl http://localhost/health
# Response: firewall ok

# Proxy health check (internal only)
curl http://172.25.0.3/health
# Response: healthy
```

### Blocked Requests

```bash
# Requests with suspicious user agents are blocked
curl -A "bot" http://localhost/
# Response: 403 Forbidden

# Requests to sensitive paths are blocked
curl http://localhost/admin
# Response: 403 Forbidden

curl http://localhost/config
# Response: 403 Forbidden
```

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

# Test the setup
curl http://localhost/              # → application1
curl http://localhost/api/          # → application2
```

### Viewing Logs

```bash
# Firewall logs (real-time)
docker-compose logs -f nginx-firewall

# Proxy logs (real-time)
docker-compose logs -f nginx-proxy

# Application logs
docker-compose logs -f application1
docker-compose logs -f application2

# Or view locally
tail -f logs/firewall/access.log
tail -f logs/proxy/access.log
```

### Stopping the Project

```bash
# Stop all services
docker-compose down

# Stop and remove volumes
docker-compose down -v
```

## IP Address Information in Responses

Both applications display IP information to help understand the traffic flow:

- **Client IP**: The source IP of the connection as seen by the application
  - Should be 172.25.0.1 (Docker gateway) when accessed from host
  - Represents the upstream server (nginx-proxy)

- **Forwarded IP**: The X-Forwarded-For header value
  - Should be 172.25.0.1 (Docker gateway) when accessed from host
  - Represents the original client IP passed through the proxy chain
  - Set by nginx-firewall and trusted by nginx-proxy

## Security Features

### Firewall Layer (nginx-firewall)

1. **Rate Limiting**: Prevents abuse with request limits per second
2. **User Agent Filtering**: Blocks known bots and crawlers
3. **Security Headers**: Protects against XSS, clickjacking, MIME sniffing
4. **Path Blocking**: Prevents access to sensitive paths
5. **Access Logging**: Tracks all incoming requests

### Proxy Layer (nginx-proxy)

1. **Header Trust**: Only trusts X-Forwarded-For from firewall
2. **IP Validation**: Validates real client IP against access rules
3. **Access Control**: Restricts /api endpoint to host machine
4. **Error Handling**: Redirects denied access gracefully
5. **Logging**: Logs all routing decisions

## Development

### Modifying Application Code

Both Spring Boot applications are located in:
- `app1/src/main/java/com/example/api1/demo/routes/Controller.java`
- `app2/src/main/java/com/example/api2/demo/routes/Controller.java`

After modifying, rebuild with:
```bash
docker-compose down
docker-compose up --build
```

### Modifying Nginx Configuration

- Firewall config: `nginx-firewall.conf`
- Proxy config: `nginx-proxy.conf`

After modifying, restart with:
```bash
docker-compose restart
```

### Modifying Docker Network

Network configuration is in `docker-compose.yml`:
```yaml
networks:
  app-network:
    driver: bridge
    ipam:
      config:
        - subnet: 172.25.0.0/16
```

Changes require:
```bash
docker-compose down -v
docker-compose up --build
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

### /api endpoint returning 403

1. Verify request is from host machine (Docker gateway)
2. Check if IP is in allowed list: `127.0.0.1`, `::1`, `172.25.0.1`
3. Review proxy access logs for denied requests

### Rate limiting blocking legitimate traffic

Adjust rate limiting in `nginx-firewall.conf`:
```conf
limit_req_zone $binary_remote_addr zone=api_limit:10m rate=10r/s;
```

Change the `rate=10r/s` to a higher value as needed.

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
