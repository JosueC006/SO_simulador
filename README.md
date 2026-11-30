# Simulador de Sistema Operacional Modular

Simulador em Java, dividido em 5 etapas incrementais. Cada etapa se apoia na anterior: o sistema de arquivos grava em um dispositivo de E/S, que grava em um arranjo RAID. A segurança protege todos os comandos, e a memória e os processos usam essa mesma base.

## Acesso Online

O simulador está disponível para acesso diretamente pelo navegador, sem necessidade de instalar Java ou baixar o projeto:

🌐 **[Acessar o Simulador](https://so-simulator.onrender.com/)**

> Na hospedagem gratuita, o serviço pode entrar em suspensão após um período de inatividade. O primeiro acesso após esse período pode levar alguns instantes para carregar.

## Requisitos

- Java 21 ou superior para executar o JAR disponibilizado.
- Maven (necessário para compilar o projeto a partir do código-fonte).
- Docker (opcional, para execução local em container).

Desenvolvido utilizando JDK 25.

## Execução Local

### Via Maven

Na raiz do projeto, execute:

```bash
mvn clean package
java -jar target/so-simulator.jar
```

Ao iniciar, é preciso fazer login. O usuário inicial é `root`, com senha `root`. Digite `help` para ver todos os comandos.

> Nenhum estado é persistido: usuários, arquivos e processos são recriados a cada execução.

## Arquitetura

```
FileSystem ──► IoDevice ──► RaidDevice ──► Disco, Disco, Disco
 (árvore,      (fila de      (RAID 0/1/4/5)   (blocos em memória)
  ACL, cripto)  E/S, braço)

SecurityContext  (usuários, sessão, auditoria)  ◄── consultado por Shell, FileSystem e Process
MemoryManager    (área reservada + paginação)   ◄── usado por ProcessManager
ProcessManager   (PCB, CpuScheduler, ThreadManager)
```

```
src/main/java/sosimulator/
├── Main.java, Shell.java        # montagem das camadas e interpretador de comandos
├── disk/      BlockDevice, Disco
├── alloc/     AllocationStrategy, IndexedAllocation, FragmentationReport, DiskMapRenderer, ...
├── fs/        FsNode, FileNode, DirectoryNode, PathResolver, FileSystem, AntivirusScanner
├── io/        IoDevice, DiskScheduler (FCFS, SSTF, SCAN, C-SCAN), ScheduleResult
├── raid/      RaidDevice, RaidLevel
├── security/  User, UserManager, PasswordHasher, Session, AccessController,
│              Permissions, CryptoService, IntegrityRegistry, AuditLog, SecurityContext
├── memory/    ReservedRegion, PagedMemory, MemoryManager, ReplacementAlgorithm, ...
└── process/   Pcb, ProcessManager, CpuScheduler, ThreadManager, ProcessState, Syscall
```

A decisão central é que o `FileSystem` conhece apenas a interface `BlockDevice`. Por isso o escalonador de disco e o RAID entram como camadas no meio do caminho, sem alterar a lógica de arquivos.

## Funcionalidades por etapa

### Etapa 1: Sistema de arquivos
- Árvore de diretórios com caminhos absolutos e relativos (`.`, `..`, normalização).
- CRUD: `mkdir`, `rmdir`, `create`, `write_file`, `read_file`, `rm`, `mv`, `ls`, `cd`, `pwd`, `tree`.
- Alocação **indexada (i-node)**: a raiz e cada arquivo ocupam um bloco de i-node, mais os blocos de dados. Diretórios comuns ficam só como metadados em memória.
- `fs_status [--details]`: mapa de blocos, fragmentação interna por arquivo, fragmentação externa e necessidade de compactação.

### Etapa 2: Entrada/Saída e armazenamento
- Cada leitura/escrita do sistema de arquivos vira uma requisição na fila do `IoDevice` (bloco convertido em trilha, 200 trilhas).
- Escalonamento do braço: **FCFS, SSTF, SCAN e C-SCAN**, com deslocamento total (`io_sched`, `io_req`, `io_head`, `io_flush`, `io_queue`).
- **RAID 0, 1, 4 e 5** com paridade XOR, falha forçada de disco e reconstrução (`raid_status`, `raid_stripe`, `raid_fail`, `raid_replace`).
- O SSD com *wear leveling* não foi implementado (o enunciado o trata como alternativa).

### Etapa 3: Segurança
- Modo usuário e modo kernel: operações críticas exigem `root`.
- Usuários e grupos, com senhas em **SHA-256 + salt** (10 mil iterações).
- Permissões estilo Unix **rwx** para dono, grupo e outros (`chmod`, `chown`), com quadro de negação e registro no log.
- Criptografia em repouso com **AES-GCM** e chave derivada por PBKDF2 (`encrypt_file`, `decrypt_file`).
- Antivírus simulado: compara o hash SHA-256 de cada bloco com o registro oficial e procura assinaturas maliciosas (`antivirus_scan`). O comando `disk_tamper` simula um ataque direto ao disco.
- `audit_log` registra logins, acessos negados e operações sensíveis.

### Etapa 4: Gerenciamento de memória
- **Alocação híbrida**: área reservada contígua (4 MB, first-fit) para processos críticos e região dinâmica paginada (128 KB, páginas de 4 KB) para processos normais.
- Fragmentação externa e `memory_compact --reserved`; fragmentação interna por processo.
- Tradução de endereços (`translate_address`), page fault com swap e substituição **LRU, Segunda Chance e FIFO** (`execute_step`, `set_replacement`).
- `memory_status`, `frag_report` e relatório periódico (`memory_report_interval`).

### Etapa 5: Processos e concorrência
- PCB com ciclo de vida NOVO → PRONTO → EXECUTANDO → BLOQUEADO → CONCLUÍDO.
- Syscalls agendadas (`--syscall "read_disk at 3ms (duration: 4ms)"`) ou aleatórias, com bloqueio automático.
- Escalonador **Priority + Round-Robin** com preempção (`schedule`) e execução passo a passo com referências a páginas (`run_simulation`).
- Threads com **mutex** (fila FIFO, bloqueio automático e detecção de deadlock): `thread_create`, `thread_run`, `thread_status`.
- Métricas: WT, TAT, tempo de resposta, trocas de contexto, utilização da CPU e taxa de page fault.

## Decisões de projeto e simplificações

- **Tempo**: 1 passo da CPU equivale a 1 ms. O LRU usa relógio lógico (cada acesso avança uma unidade), não tempo real.
- **Exemplo 5.4 do enunciado**: ele mostra o PID 101 rodando 3 ms seguidos com quantum de 2 ms. O simulador segue as regras declaradas, então os números diferem do exemplo, mas são consistentes.
- **Syscall `at Nms`**: é o tempo de CPU do processo, não o relógio global. A E/S aleatória usa semente fixa, o que torna a demonstração reproduzível.
- **ACL**: só o objeto final é verificado (e `x` no `cd`), sem exigir `x` em todo o caminho. O root ignora a ACL.
- **Hashes e usuários** ficam em memória. Um sistema real os persistiria e protegeria.
- **Swap**: simulado por uma flag na tabela de páginas, sem disco real.
- **Compactação**: apenas reajusta endereços. Um SO real também copiaria o conteúdo e atualizaria os registradores base.
- **Threads**: executam em roteiros determinísticos e não consomem o `burst` do processo.
- **Hash de senha**: SHA-256 com salt e iterações atende ao enunciado. Em produção seria usado bcrypt, scrypt ou PBKDF2.
