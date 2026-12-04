# RecetaYa · Evaluación 3

Documentación técnica de la rama `evaluacion-3`  
Asignatura: JVY0101 · Entorno académico AWS Academy  
Fecha de validación: 4 de diciembre de 2026

Este documento complementa el README y conserva la historia del proyecto de las evaluaciones anteriores. Describe la implementación y las pruebas de la Evaluación 3; no contiene credenciales.

## 1. Objetivo

Permitir la emisión de recetas sin depender de la disponibilidad inmediata del inventario. La reserva y el consumo de medicamentos se procesan de forma asíncrona; el farmacéutico consulta las reservas activas y registra la dispensación. Se utilizan datos ficticios de prueba.

## 2. Arquitectura

```mermaid
flowchart TD
    C["Clientes: médico / farmacéutico"] -->|HTTPS| G["API Gateway HTTP API"]
    G -->|VPC Link| ALB["Application Load Balancer interno"]
    subgraph SW["Docker Swarm sobre EC2: Manager y Worker"]
      A["Auth"]
      R["Recetas"]
      I["Inventario"]
      D["Dispensación"]
    end
    ALB --> A
    ALB --> R
    ALB --> I
    ALB --> D
    A --> DB["Amazon RDS PostgreSQL: 4 bases lógicas"]
    R --> DB
    I --> DB
    D --> DB
    R -->|Solicitud de reserva| Q["SQS solicitudes de inventario"]
    D -->|Solicitud de consumo| Q
    Q --> L["AWS Lambda"]
    L -->|HTTP interno autenticado| ALB
    I --> QR["SQS resultados recetas"]
    I --> QD["SQS resultados dispensación"]
    QR --> R
    QD --> D
    D -->|Validación HTTP interna| R
    D -->|Validación HTTP interna| I
    Q -.-> DLQ["Colas de mensajes fallidos"]
    QR -.-> DLQ
    QD -.-> DLQ
```

Los servicios Java 21/Spring Boot se empaquetan en contenedores Docker. Swarm distribuye las tareas entre dos instancias EC2. RDS mantiene bases lógicas y usuarios separados por servicio. Los mensajes se publican mediante bandejas de salida persistentes (outbox). Lambda consume la cola de solicitudes y llama al endpoint interno de Inventario. Las respuestas se publican en las colas correspondientes.

## 3. Microservicios

| Servicio | Puerto interno | Responsabilidad |
|---|---:|---|
| `auth` | 8081 | Registro, autenticación y emisión de JWT. |
| `inventario` | 8080 | Catálogo, sucursales, existencias, reserva y consumo. |
| `recetas` | 8082 | Emisión de recetas, solicitudes asíncronas y estado de reserva. |
| `dispensacion` | 8083 | Validación de receta y reserva activa, registro y confirmación de consumo. |

La API externa utiliza HTTPS. La autorización JWT y los roles se comprueban en los microservicios; el API Gateway actúa como punto de entrada con integración privada al balanceador, limitación de solicitudes y registro de accesos. El endpoint interno de Lambda no se publica en el Gateway.

## 4. Flujo de negocio

1. El médico se autentica y emite una receta. Recetas registra la solicitud y devuelve `ACEPTADA_PENDIENTE_RESERVA`.
2. La solicitud llega a SQS. Lambda la entrega a Inventario, que reserva existencias o informa el rechazo.
3. Recetas recibe el resultado y pasa a `RESERVADA` si la operación fue exitosa.
4. El farmacéutico consulta `GET /api/v1/inventario/reservas`. El listado incluye únicamente reservas activas.
5. Dispensación comprueba la receta y la reserva; solicita el consumo asíncrono. Su estado pasa de `PENDIENTE_CONSUMO` a `COMPLETADA`.
6. Inventario reduce las cantidades físicas y reservadas de forma consistente; la reserva consumida deja de aparecer en el listado activo.

La idempotencia evita volver a descontar el stock ante una dispensación repetida de la misma receta.

## 5. Rutas utilizadas en las pruebas

| Método | Ruta | Acceso / propósito |
|---|---|---|
| POST | `/api/v1/autenticacion/registro` | Registro de médico |
| POST | `/api/v1/autenticacion/iniciar-sesion` | Autenticación |
| POST | `/api/v1/recetas` | Emisión de receta por médico |
| GET | `/api/v1/recetas/{id}` | Consulta de receta propia por médico |
| GET | `/api/v1/inventario/medicamentos` | Consulta de catálogo |
| GET | `/api/v1/inventario/reservas` | Farmacéutico; reservas activas |
| GET | `/api/v1/inventario/reservas/{recetaId}` | Farmacéutico; estado de reserva individual |
| POST | `/api/v1/dispensaciones` | Farmacéutico; solicitud de dispensación |
| GET | `/api/v1/dispensaciones/{id}` | Consulta de resultado de dispensación |

La URL pública utilizada en el laboratorio fue `https://4h91cf3qyl.execute-api.us-east-1.amazonaws.com`. Su disponibilidad depende de AWS Academy.

## 6. Automatización CI/CD

```mermaid
flowchart LR
    Git["GitHub"] --> T["Maven + Docker: 4 servicios"]
    T --> CF["CloudFormation"]
    CF --> E["Amazon ECR"]
    E --> S["AWS Systems Manager"]
    S --> W["Docker Swarm"]
    W --> V["Health checks + API Gateway"]
```

- Workflow integrado: `.github/workflows/recetaya-ev3.yml`.
- Workflow reutilizable de despliegue: `.github/workflows/desplegar-ev3.yml`.
- Scripts: `infraestructura/scripts/configurar-cloud.sh` y `infraestructura/scripts/desplegar-swarm.sh`.
- La ejecución de publicación y despliegue se inicia manualmente con `publicar=true`; las etapas se encadenan sin intervención intermedia.
- CloudFormation valida y reconcilia seis stacks existentes, conserva sus parámetros y bloquea cambios que puedan eliminar o reemplazar recursos.
- Las imágenes se etiquetan con identificador de ejecución e intento. Systems Manager actualiza los servicios y comprueba su salud. El workflow verifica también las respuestas HTTP esperadas del Gateway.
- La configuración de CloudFormation validada corresponde a una infraestructura existente, no a una instalación integral desde una cuenta vacía.

### Requisitos para una nueva ejecución

AWS Academy activo, credenciales temporales vigentes en GitHub Secrets, EC2 en ejecución, RDS disponible y Manager conectado a SSM. No incluir claves, tokens ni secretos en archivos versionados. Las credenciales temporales deben retirarse de GitHub al terminar las demostraciones. Si se reinicia el laboratorio, revisar el estado de los recursos antes de desplegar.

Desde la raíz del repositorio, con GitHub CLI autenticado y los requisitos anteriores cumplidos:

```powershell
gh workflow run recetaya-ev3.yml --ref evaluacion-3 -f publicar=true
```

No es necesario ejecutar este comando para revisar la evidencia histórica.

## 7. Resultados de validación

| Prueba | Resultado observado |
|---|---|
| Suite Maven de los cuatro servicios | 66 pruebas aprobadas (11 Auth, 33 Inventario, 13 Recetas, 9 Dispensación) |
| Última suite local de Inventario | 33 pruebas, cero fallos y errores |
| Pipeline integrado #8 | 7/7 trabajos exitosos; 7 min 50 s |
| Último despliegue independiente | 2 min 16 s; commit `e052a6c` |
| Recuperación automática de contenedor | 25 segundos; Swarm creó una tarea nueva |
| Indisponibilidad de Inventario | HTTP 502 durante interrupción; receta aceptada en 691 ms |
| Procesamiento posterior | La receta pasó a `RESERVADA` tras recuperarse Inventario |
| Autorización del listado | Sin token: 401; médico: 403; farmacéutico: 200 |
| Listado de reservas | Receta reservada visible; lista vacía después de dispensarla en la prueba final |
| Stock en prueba final | Físico 94 → 93; reservado final 0; disponible final 93 |
| Repetición de dispensación | Validada previamente sin descuento duplicado |

Identificador de la receta de la prueba funcional final: `9b8bca05-3386-47c3-ad5a-d77ec83361c8`.

## 8. Evidencias

Las capturas adjuntas corresponden a ejecuciones reales de GitHub Actions y al historial de commits. Los resultados funcionales se transcriben de las salidas de PowerShell de la evaluación; no se presentan como capturas de dichas pruebas.

### Pipeline integrado

[GitHub Actions: ejecución 47256228706](https://github.com/tomashoytbarri24/RecetaYa-Evaluacion3/actions/runs/47256228706) · commit `b5ae71e`.

![Pipeline integrado exitoso](evidencias/01-pipeline-integrado.png)

### Último despliegue funcional

[GitHub Actions: ejecución 47262399395](https://github.com/tomashoytbarri24/RecetaYa-Evaluacion3/actions/runs/47262399395) · commit `e052a6c` · imagen `ci-47260777730-1`.

![Despliegue exitoso](evidencias/02-despliegue-final.png)

El pipeline que publicó esa versión se interrumpió en el despliegue por instancias EC2 detenidas. Se recuperaron las instancias, se comprobó SSM y se reutilizaron las cuatro imágenes publicadas mediante el workflow de despliegue independiente, que finalizó correctamente.

### Trazabilidad

[Historial de la rama evaluacion-3](https://github.com/tomashoytbarri24/RecetaYa-Evaluacion3/commits/evaluacion-3/)

![Historial de commits](evidencias/03-historial-commits.png)

## 9. Alcances y limitaciones

- La prueba de recuperación demuestra reposición de una tarea Swarm, no tolerancia a la pérdida total del único Manager. El clúster no acredita alta disponibilidad multizona de los nodos.
- Recetas mantiene `RESERVADA` como resultado de la reserva incluso después del consumo. Inventario registra `CONSUMIDA` y Dispensación `COMPLETADA`; el listado activo se basa en Inventario. La consulta individual de receta dispensable puede mostrar el estado de reserva histórico; la validación de dispensación verifica también Inventario.
- La protección de rutas se valida en los servicios, no mediante un authorizer JWT propio del Gateway.
- El pipeline de CloudFormation reconcilia recursos existentes. El mecanismo de reversión de imágenes no se ha probado provocando un despliegue fallido y no revierte migraciones de datos.
- Las pruebas son académicas y utilizan datos ficticios. No equivalen a una certificación de seguridad o disponibilidad de producción.

## 10. Repositorio

[RecetaYa-Evaluacion3](https://github.com/tomashoytbarri24/RecetaYa-Evaluacion3) · rama `evaluacion-3`. Último commit funcional validado: `e052a6c`. Se conserva la autoría previa en el historial del repositorio.
