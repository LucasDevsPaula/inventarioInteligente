# Inventário Inteligente

API REST em **Spring Boot** para cadastro de ativos de TI (notebooks, celulares, monitores, switches, etc.) a partir de **fotos das etiquetas**. As imagens são analisadas por IA multimodal (**Google Gemini**), que extrai fabricante, modelo, patrimônio, service tag, IMEI, MAC address e outros dados. O sistema associa cada ativo a um colaborador, salva as fotos renomeadas em padrão e permite exportar todo o inventário para uma planilha Excel no layout do setor.

---

## Sumário

- [Funcionalidades](#funcionalidades)
- [Arquitetura](#arquitetura)
- [Estrutura do projeto](#estrutura-do-projeto)
- [Modelo de dados](#modelo-de-dados)
- [Rotas da API](#rotas-da-api)
- [Funções e responsabilidades](#funções-e-responsabilidades)
- [Configuração e execução](#configuração-e-execução)
- [Tecnologias](#tecnologias)

---

## Funcionalidades

- **Cadastro de item com foto(s)**: envia uma ou mais fotos de um ativo, a IA extrai os dados e o ativo é salvo no banco.
- **Identificação automática do tipo**: se o tipo do equipamento não for informado, a IA o identifica a partir da imagem. Valores desconhecidos caem em `OUTRO`.
- **CRUD de colaboradores**: cadastro, consulta, atualização e exclusão em `/api/colaboradores`, identificado pela matrícula.
- **Vínculo por matrícula**: o ativo é vinculado a um colaborador já cadastrado apenas pela matrícula. Matrícula inexistente retorna `404`.
- **Deduplicação de ativos**: um ativo existente é reaproveitado (e atualizado) quando coincide por **patrimônio**, **service tag/serial** ou **IMEI 1**.
- **Renomeação padronizada das fotos**: no formato `TIPO - PATRIMÔNIO - SERIAL[ - FOTO n].ext`. Quando não há nenhum identificador, gera `TIPO - SEM_ID_n[ - FOTO n].ext`, sem sobrescrever arquivos existentes.
- **Processamento em lote**: envia várias fotos de uma vez; cada foto é processada de forma independente e o retorno detalha sucessos e falhas.
- **Histórico de fotos**: cada foto salva gera um registro em `registros_inventario`, vinculado ao ativo.
- **Exportação para Excel (.xlsx)**: gera uma planilha "Inventário T3 SBCR" com todos os ativos e colaboradores, com cabeçalho estilizado e colunas auto-ajustadas.
- **Visualização de fotos**: serve as imagens armazenadas em disco pela API.
- **Tratamento padronizado de erros**: erros de validação retornam `400`; falhas internas retornam `500` com mensagem genérica.
- **Documentação interativa**: a biblioteca springdoc-openapi está incluída, então a documentação Swagger fica disponível pelos caminhos padrão (`/swagger-ui.html` e `/v3/api-docs`).

---

## Arquitetura

O projeto segue uma arquitetura em **camadas** clássica do Spring:

```
 Cliente (front-end / Postman / Swagger)
            │  HTTP multipart/form-data  ·  JSON  ·  XLSX
            ▼
 ┌──────────────────────────────┐
 │ Controller                   │  InventarioController  (/api/inventario)
 │ Tratamento de erros          │  ApiExceptionHandler  (@RestControllerAdvice)
 └──────────────┬───────────────┘
                ▼
 ┌──────────────────────────────┐
 │ Service (regras de negócio)  │  InventarioService
 │                              │   ├─ GeminiVisionService  → Google Gemini (IA)
 │                              │   └─ FotoStorageService   → disco local
 └──────────────┬───────────────┘
                ▼
 ┌──────────────────────────────┐
 │ Repository (Spring Data JPA) │  Ativo / Colaborador / RegistroInventario
 └──────────────┬───────────────┘
                ▼
          PostgreSQL
```

### Principais decisões

| Aspecto | Escolha |
|---|---|
| Framework | Spring Boot 4.1.1 (parent POM), Java 21 |
| Web | Spring Web MVC, JSON com records (DTOs imutáveis) |
| Persistência | Spring Data JPA / Hibernate sobre PostgreSQL |
| IA | SDK oficial `google-genai` (modelo `gemini-3.6-flash`), entrada multimodal com imagens em Base64 |
| Armazenamento de fotos | Sistema de arquivos local (`./fotos_inventario`) |
| Planilhas | Apache POI (`poi-ooxml`) gerando `.xlsx` em memória |
| Boilerplate | Lombok (`@Builder`, `@Getter/@Setter`, `@RequiredArgsConstructor`, `@Slf4j`) |
| Documentação | springdoc-openapi 3.0.2 |
| Transações | `@Transactional` no processamento de item |
| CORS | Liberado para qualquer origem (`@CrossOrigin(origins = "*")`) no controller |

### Fluxo de cadastro de um item

1. O controller recebe o `multipart/form-data` e o converte em `CadastroItemRequest`.
2. `InventarioService.processarItem` valida se há ao menos uma foto.
3. `GeminiVisionService.extrairDados` envia o prompt e as imagens ao Gemini e converte a resposta JSON em `DadosExtraidosFotoDto`.
4. Define o tipo do equipamento (informado > identificado pela IA > `OUTRO`).
5. Cria ou atualiza o `Colaborador` pela matrícula.
6. Procura um `Ativo` existente por patrimônio, service tag ou IMEI; cria ou atualiza.
7. Para cada foto: gera o nome padronizado (`FotoStorageService.gerarNomePadrao`), grava o arquivo em disco e registra um `RegistroInventario`.
8. Retorna `ItemInventarioResponse` com os dados do ativo, o colaborador, a localização detectada na foto e os caminhos salvos.

---

## Estrutura do projeto

```
inventarioInteligente/
├── pom.xml                         # Dependências e build (Maven)
├── mvnw / mvnw.cmd                 # Maven Wrapper
├── fotos_inventario/               # Fotos salvas (gerado em tempo de execução)
└── src/
    ├── main/
    │   ├── java/com/assistente/inventario/
    │   │   ├── InventarioApplication.java        # Ponto de entrada
    │   │   ├── controller/
    │   │   │   └── InventarioController.java     # Endpoints REST
    │   │   ├── service/
    │   │   │   ├── InventarioService.java        # Regras de negócio
    │   │   │   ├── GeminiVisionService.java      # Integração com a IA
    │   │   │   └── FotoStorageService.java       # Armazenamento e nomes de arquivo
    │   │   ├── repository/
    │   │   │   ├── AtivoRepository.java
    │   │   │   ├── ColaboradorRepository.java
    │   │   │   ├── RegistroInventarioRepository.java
    │   │   │   └── SetorRepository.java
    │   │   ├── model/
    │   │   │   ├── Ativo.java
    │   │   │   ├── Colaborador.java
    │   │   │   ├── RegistroInventario.java
    │   │   │   ├── Setor.java
    │   │   │   └── enums/TipoEquipamento.java
    │   │   ├── dto/                              # Records de entrada e saída
    │   │   └── errors/
    │   │       └── ApiExceptionHandler.java      # Handler global de exceções
    │   └── resources/
    │       └── application.yaml                  # Configuração (não versionado)
    └── test/
        └── java/com/assistente/inventario/
            └── InventarioApplicationTests.java   # Teste de carregamento de contexto
```

---

## Modelo de dados

### `colaboradores`
| Campo | Tipo | Observação |
|---|---|---|
| `id` | BIGINT | PK, identidade |
| `matricula` | VARCHAR(50) | Única, obrigatória |
| `nome` | VARCHAR(150) | Único, obrigatório |
| `cargo` | VARCHAR(150) | Obrigatório |
| `setor` | VARCHAR(100) | |
| `data_cadastro` | TIMESTAMP | Preenchido automaticamente na criação |

### `setores`
| Campo | Tipo | Observação |
|---|---|---|
| `id` | BIGINT | PK, identidade |
| `nome` | VARCHAR(100) | Único, obrigatório. Criado automaticamente ao informar `setorAtivo` |

### `ativos`
| Campo | Tipo | Observação |
|---|---|---|
| `id` | BIGINT | PK, identidade |
| `colaborador_id` | BIGINT | FK → `colaboradores` |
| `setor_id` | BIGINT | FK → `setores`. Setor (local) do ativo, independente do setor do colaborador |
| `tipo_equipamento` | VARCHAR(50) | Enum `TipoEquipamento`, obrigatório |
| `fabricante`, `modelo`, `processador` | VARCHAR | |
| `patrimonio` | VARCHAR(50) | |
| `service_tag_serial` | VARCHAR(100) | Armazenado em maiúsculas no fluxo de cadastro |
| `numero_serie` | VARCHAR(100) | |
| `imei_1` | VARCHAR(20) | |
| `mac_address` | VARCHAR(50) | |
| `linha_corporativa` | VARCHAR(30) | Número da linha/chip corporativo |
| `status` | VARCHAR(30) | Padrão `EM_USO` |
| `data_atualizacao` | TIMESTAMP | Atualizado a cada persistência |

### `registros_inventario`
| Campo | Tipo | Observação |
|---|---|---|
| `id` | BIGINT | PK, identidade |
| `ativo_id` | BIGINT | FK → `ativos`, obrigatório |
| `nome_arquivo_original` | VARCHAR | Nome enviado pelo cliente |
| `nome_arquivo_renomeado` | VARCHAR | Nome final no disco |
| `caminho_foto` | VARCHAR(500) | Caminho absoluto do arquivo |
| `localizacao` | VARCHAR(255) | Campo mapeado na entidade, sem preenchimento no fluxo atual |
| `criado_em` | TIMESTAMP | Preenchido automaticamente |

### Enum `TipoEquipamento`
`NOTEBOOK`, `DESKTOP`, `IMPRESSORA`, `MONITOR`, `TECLADO`, `MOUSE`, `SWITCH`, `SERVIDOR`, `CELULAR`, `AUTOTRANSFORMADOR`, `CADEADO`, `CAMERA`, `CENTRAL_TELEFONICA`, `CONDICIONADOR_DE_AR`, `CONTROLE_DE_ACESSO`, `DISTRIBUIDOR_OPTICO`, `FIREWALL`, `LEITOR_BIOMETRICO`, `MONITOR_FID`, `NOBREAK`, `RACK`, `STORAGE`, `TBOX`, `TABLET`, `TELEFONE`, `GBIC`, `MOCHILA`, `FID`, `OUTRO`.

> O schema é gerado pelo Hibernate com `ddl-auto: update`.

---

## Rotas da API

Base: `http://localhost:8080/api/inventario`

### 1. Processar um item
`POST /api/inventario/processar-item`

- **Content-Type:** `multipart/form-data`
- **Parâmetros:**

| Campo | Tipo | Obrigatório | Descrição |
|---|---|---|---|
| `matricula` | texto | Sim | Matrícula de um colaborador já cadastrado (ver `/api/colaboradores`) |
| `setorAtivo` | texto | Não | Setor (local) do ativo. Se omitido em um ativo já existente, mantém o atual; em ativo novo, usa `setor` como padrão |
| `tipoEquipamento` | enum | Não | Se omitido, a IA tenta identificar |
| `fotos` | arquivo(s) | Sim | Pelo menos uma imagem |

- **Resposta `200 OK`:** `ItemInventarioResponse` (ID do ativo, dados do colaborador, dados do equipamento, status, localização, nomes e caminhos das fotos, data de registro).
- **Erros:** `400` sem fotos ou sem matrícula; `404` se a matrícula não existir; `500` em falha da IA ou do banco.

### 2. Processar lote de fotos
`POST /api/inventario/processar-lotes`

- **Content-Type:** `multipart/form-data`
- **Parâmetros:** os mesmos de `processar-item`, mas `fotos` recebe **várias** imagens. Todas usam o mesmo colaborador e o mesmo tipo informado.
- **Resposta:**
  - `200 OK` quando todas as fotos foram processadas com sucesso;
  - `207 Multi-Status` quando houve ao menos uma falha.
- **Corpo:** `ProcessarLoteResponse` com `total`, `sucesso`, `falha` e a lista `itens` (cada um com `ok`, `payload` ou `erro`).

### 3. Exportar inventário para Excel
`GET /api/inventario/exportar-excel`

- **Resposta `200 OK`:** arquivo `inventario_t3_sbcr.xlsx` (`Content-Disposition: attachment`).
- Gera uma linha por ativo, com 24 colunas (a coluna SETOR vem do setor do ativo) (matrícula, nome, cargo, setor, equipamento, fabricante, service tag, IMEI, patrimônio, modelo, nº de série, MAC, status, linha corporativa, processador, entre outras). Colunas sem dado correspondente são preenchidas com `N/A` ou valores fixos do layout.

### 4. Colaboradores (CRUD)
Base: `http://localhost:8080/api/colaboradores`. Identificação pela **matrícula**, que é imutável.

| Método | Rota | Descrição | Respostas |
|---|---|---|---|
| `POST` | `/api/colaboradores` | Cadastra um colaborador (`matricula`, `nome`, `cargo` obrigatórios; `setor` opcional) | `201`, `400`, `409` (matrícula ou nome já existentes) |
| `GET` | `/api/colaboradores?nome=&setor=` | Lista; filtros opcionais por nome (parcial) e setor | `200` |
| `GET` | `/api/colaboradores/{matricula}` | Consulta um colaborador | `200`, `404` |
| `PUT` | `/api/colaboradores/{matricula}` | Atualiza `nome`, `cargo` e `setor` (a matrícula da URL é usada; `matricula` do corpo é ignorada) | `200`, `400`, `404`, `409` (nome em uso por outro) |
| `DELETE` | `/api/colaboradores/{matricula}` | Exclui o colaborador | `204`, `404`, `409` (possui ativos vinculados) |

- Para excluir um colaborador com ativos, reatribua ou remova os ativos antes.

### 5. Visualizar foto
`GET /api/inventario/fotos/{nomeArquivo}`

- **Parâmetro de caminho:** `nomeArquivo`, o nome final da foto (ex.: `NOTEBOOK - 123456 - 4VP7TY3.jpg`).
- **Resposta `200 OK`:** imagem com `Content-Type: image/jpeg`.
- **Erros:** `404` se o arquivo não existir; `500` em erro de leitura.

### Documentação interativa (springdoc)
- Swagger UI: `GET /swagger-ui.html`
- Especificação OpenAPI: `GET /v3/api-docs`

---

## Funções e responsabilidades

### Controller: `InventarioController`
| Método | Rota | Descrição |
|---|---|---|
| `processarItem` | `POST /processar-item` | Recebe um item com fotos e delega ao serviço. |
| `processarLotes` | `POST /processar-lotes` | Processa várias fotos; retorna `200` ou `207` conforme o resultado. |
| `exportarExcel` | `GET /exportar-excel` | Gera e devolve a planilha `.xlsx`. |
| `exibirFoto` | `GET /fotos/{nomeArquivo}` | Localiza a foto no diretório de armazenamento e a devolve. |

### Controller: `ColaboradorController`
| Método | Rota | Descrição |
|---|---|---|
| `criar` / `listar` / `buscarPorMatricula` / `atualizar` / `excluir` | `/api/colaboradores` | CRUD de colaboradores, delegando a `ColaboradorService`. |

### Service: `InventarioService`
| Método | Descrição |
|---|---|
| `processarItem(CadastroItemRequest)` | Fluxo completo de cadastro: IA, tipo, colaborador, ativo, fotos e registros. Transacional. |
| `processarLote(CadastroLoteRequest)` | Chama `processarItem` para cada foto, isolando falhas e contabilizando totais. |
| `exportarExcel()` | Monta a planilha de todos os ativos com Apache POI. |

### Service: `ColaboradorService`
| Método | Descrição |
|---|---|
| `criar(ColaboradorRequest)` | Valida campos obrigatórios; `409` se matrícula ou nome já existirem. |
| `listar(nome, setor)` | Lista com filtros opcionais por nome (parcial) e setor. |
| `buscarPorMatricula(matricula)` | `404` se não existir. |
| `atualizar(matricula, ColaboradorRequest)` | Mantém a matrícula; `409` se o nome estiver em uso por outro colaborador. |
| `excluir(matricula)` | `404` se não existir; `409` se houver ativos vinculados. |

### Service: `GeminiVisionService`
| Método | Descrição |
|---|---|
| `GeminiVisionService(apiKey)` | Construtor; cria o cliente do Gemini com a chave de `gemini.api.key`. |
| `extrairDados(files, tipoInformado)` | Monta o prompt com as imagens em Base64, chama o modelo, limpa a resposta e converte o JSON em `DadosExtraidosFotoDto`. Lança `RuntimeException` em caso de falha. |

### Service: `FotoStorageService`
| Método | Descrição |
|---|---|
| `FotoStorageService(diretorio)` | Cria o diretório de fotos, se não existir. |
| `gerarNomePadrao(tipo, dados, nomeOriginal, indice, total)` | Monta o nome final da foto a partir do tipo, patrimônio e serial. Trata o caso `SEM_ID` com sequência. |
| `sanitizar(valor)` | Remove espaços e substitui caracteres inválidos em nomes de arquivo (`\ / : * ? " < > |`) por `_`. |
| `salvarFoto(file, nomeFinal)` | Copia o arquivo para o diretório de destino, substituindo se já existir. |
| `getDiretorioDestino()` | Retorna o diretório de armazenamento. |

### Repositories (Spring Data JPA)
| Interface | Consultas personalizadas |
|---|---|
| `AtivoRepository` | `existsByColaboradorId`, `findByPatrimonio`, `findByServiceTagSerialIgnoreCase`, `findByImei1`, `findByColaboradorMatricula`, `findByTipoEquipamento`, `buscarExistente(patrimonio, serviceTag, imei1)` (`@Query`, retorna o ativo que coincida com qualquer um dos identificadores). |
| `ColaboradorRepository` | `findByMatricula`, `existsByMatricula`, `findByNomeContainingIgnoreCase`, `findBySetorIgnoreCase`, `findByNomeIgnoreCase`. |
| `SetorRepository` | `findByNomeIgnoreCase`. |
| `RegistroInventarioRepository` | `findByAtivoIdOrderByCriadoEmDesc`, `findTop50ByOrderByCriadoEmDesc`. |

> Os métodos de consulta do `RegistroInventarioRepository` ainda não são usados por nenhum endpoint.

### Tratamento de erros: `ApiExceptionHandler`
| Método | Exceção | Resposta |
|---|---|---|
| `handleIllegalArgument` | `IllegalArgumentException` | `400` com `timestamp`, `status`, `error`, `message`. |
| `handleNotFound` | `RecursoNaoEncontradoException` | `404` com `timestamp`, `status`, `error`, `message`. |
| `handleConflict` | `ConflitoException` | `409` com `timestamp`, `status`, `error`, `message`. |
| `handleGeneric` | `Exception` (demais) | `500` com mensagem genérica. |

---

## Configuração e execução

### Pré-requisitos
- Java 21
- Maven (ou use o `mvnw`)
- PostgreSQL em execução
- Chave de API do Google Gemini

### Configuração
Crie o arquivo `src/main/resources/application.yaml` (ele está no `.gitignore`):

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/inventario_db
    username: postgres
    password: <sua-senha>
  jpa:
    hibernate:
      ddl-auto: update
  servlet:
    multipart:
      max-file-size: 50MB
      max-request-size: 500MB

gemini:
  api:
    key: <sua-chave-gemini>

app:
  storage:
    diretorio: ./fotos_inventario
```

Crie o banco antes de subir a aplicação:

```sql
CREATE DATABASE inventario_db;
```

### Execução

```bash
./mvnw spring-boot:run
```

A aplicação sobe em `http://localhost:8080`.

### Testes

```bash
./mvnw test
```

---

## Decisões de design e recomendações (para próximas sessões)

- **Setor por ativo:** o setor é propriedade do ativo (tabela `setores` + `ativos.setor_id`). `Colaborador.setor` representa a lotação da pessoa e não é propagado aos ativos. O Excel usa apenas o setor do ativo. Ativo novo sem `setorAtivo` herda o setor do colaborador.
  - Backfill dos ativos antigos (rodar manualmente em cópia do banco):
    ```sql
    INSERT INTO setores (nome) SELECT DISTINCT setor FROM colaboradores WHERE setor IS NOT NULL AND setor <> '';
    UPDATE ativos a SET setor_id = s.id FROM colaboradores c JOIN setores s ON s.nome = c.setor WHERE a.colaborador_id = c.id;
    ```
  - Dados já sobrescritos antes da mudança (ativos de um mesmo colaborador em setores diferentes) não são recuperáveis automaticamente.
- **Colaboradores:** CRUD em `/api/colaboradores`, identificado pela **matrícula** (imutável). O ativo é vinculado apenas pela matrícula. Matrícula inexistente → `404` (nunca cria colaborador). Exclusão de colaborador com ativos → `409`.
  - `cascade = ALL` foi removido de `Colaborador.ativos`, para que excluir um colaborador não apague ativos e fotos em cascata.
  - Validação manual via `IllegalArgumentException` → `400` (o projeto não usa `spring-boot-starter-validation`).
- **Contrato alterado:** `processar-item` e `processar-lotes` não aceitam mais `nome`, `cargo` e `setor`; clientes enviam apenas `matricula` (e opcionalmente `setorAtivo`).
- **Pendências:**
  - Não há migrations versionadas (Flyway/Liquibase). Com `ddl-auto: update`, o backfill acima é manual.
  - `localizacao` em `registros_inventario` ainda não é usada.
  - Os testes automatizados cobrem apenas `contextLoads`, que exige PostgreSQL.

## Tecnologias

- Java 21
- Spring Boot 4.1.1 (Web MVC, Data JPA)
- PostgreSQL
- Hibernate / Jakarta Persistence
- Google GenAI SDK (`com.google.genai:google-genai` 0.1.1)
- Apache POI 5.4.0 (`poi-ooxml`)
- springdoc-openapi 3.0.2
- Lombok
- Maven
