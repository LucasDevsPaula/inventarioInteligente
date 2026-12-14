# Inventário Inteligente

API REST em **Spring Boot** para cadastro de ativos de TI (notebooks, celulares, monitores, switches, etc.) a partir de **fotos das etiquetas**. As imagens são analisadas por IA multimodal (**Google Gemini**), que extrai fabricante, modelo, patrimônio, service tag, IMEI, MAC address e outros dados. O sistema associa cada ativo a um colaborador, salva as fotos renomeadas em padrão e permite exportar todo o inventário para uma planilha Excel no layout do setor.

---

## Sumário

- [Funcionalidades](#funcionalidades)
- [Ciclos de inventário](#ciclos-de-inventário)
- [Arquitetura](#arquitetura)
- [Estrutura do projeto](#estrutura-do-projeto)
- [Modelo de dados](#modelo-de-dados)
- [Rotas da API](#rotas-da-api)
- [Funções e responsabilidades](#funções-e-responsabilidades)
- [Configuração e execução](#configuração-e-execução)
- [Tecnologias](#tecnologias)

---

## Funcionalidades

- **Ciclos de inventário**: cada ciclo é uma base própria de ativos (`ativos.ciclo_id`). O ciclo 1 foi criado na migração com os ativos já existentes; novos ciclos nascem vazios. Ver [Ciclos de inventário](#ciclos-de-inventário).
- **Importação de planilha por ciclo**: cria a base de um ciclo novo comparando a planilha com o ciclo anterior. Só o que é novo, mudou ou estava sem foto fica com `tem_foto=false` (precisa de foto); o que continua igual é copiado com as fotos. Ver [Importação](#6-importar-planilha-em-um-ciclo-novo).
- **Cadastro de item com foto(s)**: envia uma ou mais fotos de um ativo, a IA extrai os dados e o ativo é salvo no banco, no **ciclo mais recente**. Sem nenhum ciclo cadastrado, retorna `400`.
- **Flag `tem_foto`**: cada ativo indica se já tem foto. Permite listar os ativos sem foto de um ciclo.
- **Identificação automática do tipo**: se o tipo do equipamento não for informado, a IA o identifica a partir da imagem. Valores desconhecidos caem em `OUTRO`.
- **CRUD de colaboradores**: cadastro, consulta, atualização e exclusão em `/api/colaboradores`, identificado pela matrícula.
- **Vínculo por matrícula**: o ativo é vinculado a um colaborador já cadastrado apenas pela matrícula. Matrícula inexistente retorna `404`.
- **Deduplicação de ativos**: um ativo existente é reaproveitado (e atualizado) quando coincide por **patrimônio**, **service tag/serial** ou **IMEI 1**.
- **Renomeação padronizada das fotos**: no formato `TIPO - PATRIMÔNIO - SERIAL[ - FOTO n].ext`. Quando não há nenhum identificador, gera `TIPO - SEM_ID_n[ - FOTO n].ext`, sem sobrescrever arquivos existentes.
- **Processamento em lote**: envia várias fotos de uma vez; cada foto é processada de forma independente e o retorno detalha sucessos e falhas.
- **Histórico de fotos**: cada foto salva gera um registro em `registros_inventario`, vinculado ao ativo.
- **Exportação para Excel (.xlsx)**: gera a planilha de um ciclo com todos os seus ativos e colaboradores, com cabeçalho estilizado e colunas auto-ajustadas. Ver [Exportação](#3-exportar-inventário-para-excel).
- **Visualização de fotos**: serve as imagens armazenadas em disco pela API.
- **Tratamento padronizado de erros**: erros de validação retornam `400`; falhas internas retornam `500` com mensagem genérica.
- **Documentação interativa**: a biblioteca springdoc-openapi está incluída, então a documentação Swagger fica disponível pelos caminhos padrão (`/swagger-ui.html` e `/v3/api-docs`).

---

## Ciclos de inventário

Um **ciclo** é um período de inventário (ex.: "Ciclo 1", "Ciclo 2"). Cada ciclo tem suas próprias linhas em `ativos`, então o histórico de um ciclo não muda quando outro é alterado.

- **Ciclo 1:** criado automaticamente na primeira subida com a migração (`CicloInicialInicializador`), com todos os ativos que já existiam. O nome vem de `app.ciclo-inicial.nome` (padrão `Ciclo 1`). A rotina é idempotente: não cria outro ciclo se já houver algum.
- **Ciclo novo:** nasce vazio. Os ativos entram pelo fluxo de fotos, que sempre usa o **ciclo mais recente**.
- **Exportação:** cada ciclo tem a sua própria planilha, com os ativos somente daquele ciclo.
- **Importação:** o ciclo novo também pode ser preenchido por planilha (`POST /api/inventario/importacao`), comparando com o ciclo imediatamente anterior.
- **Fotos:** ficam no ativo (`registros_inventario.ativo_id`), então acompanham o ciclo de cada ativo.
- **Mesmo equipamento em dois ciclos:** são duas linhas em `ativos`, uma por ciclo. Comparar um ciclo com outro depende de casar por patrimônio, service tag ou IMEI.

Para abrir um ciclo novo, crie-o antes de enviar as fotos:

```bash
curl -X POST http://localhost:8080/api/inventario/ciclos \
  -H 'Content-Type: application/json' \
  -d '{"nome":"Ciclo 2"}'
```

---

## Arquitetura

O projeto segue uma arquitetura em **camadas** clássica do Spring:

```
 Cliente (front-end / Postman / Swagger)
            │  HTTP multipart/form-data  ·  JSON  ·  XLSX
            ▼
 ┌──────────────────────────────┐
 │ Controller                   │  InventarioController, CicloInventarioController,
 │                              │  ColaboradorController
 │ Tratamento de erros          │  ApiExceptionHandler  (@RestControllerAdvice)
 └──────────────┬───────────────┘
                ▼
 ┌──────────────────────────────┐
 │ Service (regras de negócio)  │  InventarioService, CicloInventarioService,
 │                              │  ColaboradorService
 │                              │   ├─ GeminiVisionService  → Google Gemini (IA)
 │                              │   └─ FotoStorageService   → disco local
 └──────────────┬───────────────┘
                ▼
 ┌──────────────────────────────┐
 │ Repository (Spring Data JPA) │  Ativo / Colaborador / CicloInventario /
 │                              │  RegistroInventario / Setor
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
2. `InventarioService.processarItem` valida se há ao menos uma foto e busca o **ciclo mais recente**. Sem ciclo, retorna erro pedindo para criar um.
3. `GeminiVisionService.extrairDados` envia o prompt e as imagens ao Gemini e converte a resposta JSON em `DadosExtraidosFotoDto`.
4. Define o tipo do equipamento (informado > identificado pela IA > `OUTRO`).
5. Cria ou atualiza o `Colaborador` pela matrícula.
6. Procura um `Ativo` **no ciclo** por patrimônio, service tag ou IMEI; cria ou atualiza. Se já existirem linhas que coincidam, usa a primeira. Outros ciclos não são afetados.
7. Para cada foto: gera o nome padronizado (`FotoStorageService.gerarNomePadrao`), grava o arquivo em disco, registra um `RegistroInventario` e marca `tem_foto = true` no ativo.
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
    │   │   │   ├── InventarioController.java     # Itens, lotes, exportação do ciclo mais recente, fotos
    │   │   │   ├── CicloInventarioController.java # Ciclos e ativos por ciclo
    │   │   │   ├── ImportacaoController.java     # Importação de planilha e modelo
    │   │   │   └── ColaboradorController.java    # CRUD de colaboradores
    │   │   ├── service/
    │   │   │   ├── InventarioService.java        # Regras de negócio do cadastro e exportação
    │   │   │   ├── CicloInventarioService.java   # Criação e consulta de ciclos
    │   │   │   ├── ImportacaoPlanilhaService.java # Importação comparando com o ciclo anterior
    │   │   │   ├── CicloInicialInicializador.java # Migração do ciclo 1 e tem_foto (ApplicationRunner)
    │   │   │   ├── ColaboradorService.java
    │   │   │   ├── GeminiVisionService.java      # Integração com a IA
    │   │   │   └── FotoStorageService.java       # Armazenamento e nomes de arquivo
    │   │   ├── repository/
    │   │   │   ├── AtivoRepository.java
    │   │   │   ├── ColaboradorRepository.java
    │   │   │   ├── CicloInventarioRepository.java
    │   │   │   ├── RegistroInventarioRepository.java
    │   │   │   └── SetorRepository.java
    │   │   ├── model/
    │   │   │   ├── Ativo.java
    │   │   │   ├── CicloInventario.java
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
            ├── controller/                       # CicloInventarioControllerTest, ...
            ├── service/                          # Testes de serviço (Mockito)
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

### `ciclos_inventario`
| Campo | Tipo | Observação |
|---|---|---|
| `id` | BIGINT | PK, identidade |
| `nome` | VARCHAR(100) | Obrigatório |
| `criado_em` | TIMESTAMP | Preenchido automaticamente na criação |

### `setores`
| Campo | Tipo | Observação |
|---|---|---|
| `id` | BIGINT | PK, identidade |
| `nome` | VARCHAR(100) | Único, obrigatório. Criado automaticamente ao informar `setorAtivo` |

### `ativos`
| Campo | Tipo | Observação |
|---|---|---|
| `id` | BIGINT | PK, identidade |
| `ciclo_id` | BIGINT | FK → `ciclos_inventario`. Ciclo ao qual a linha pertence. Nulo só durante a migração do ciclo 1 |
| `colaborador_id` | BIGINT | FK → `colaboradores` |
| `setor_id` | BIGINT | FK → `setores`. Setor (local) do ativo, independente do setor do colaborador |
| `origem_importacao` | VARCHAR(20) | `ALTERADO` ou `NOVO` quando o ativo veio da importação com diferença ou como item novo; nulo nos demais. Define a cor da linha na exportação |
| `campos_alterados_importacao` | VARCHAR(100) | Quando `ALTERADO`, as colunas que mudaram (`MATRÍCULA`, `SETOR`), separadas por vírgula; define quais células são pintadas |
| `tem_foto` | BOOLEAN | Indica se o ativo já tem foto. Ativos antigos são preenchidos na migração |
| `tipo_equipamento` | VARCHAR(50) | Enum `TipoEquipamento`, obrigatório |
| `fabricante`, `modelo`, `processador` | VARCHAR | |
| `patrimonio` | VARCHAR(50) | |
| `service_tag_serial` | VARCHAR(100) | Armazenado em maiúsculas no fluxo de cadastro |
| `numero_serie` | VARCHAR(100) | |
| `imei_1` | VARCHAR(20) | |
| `mac_address` | VARCHAR(50) | |
| `linha_corporativa` | VARCHAR(30) | Número da linha/chip corporativo |
| `status` | VARCHAR(30) | Padrão `EM_USO` |
| `nota_fiscal`, `nota_fiscal_se` | VARCHAR(50) | Números das notas fiscais, preenchidos pela importação |
| `recebido` | DATE | Data de recebimento. Na importação aceita data do Excel, `yyyy-MM-dd`, `dd/MM/yyyy` e `MM/dd/yyyy` (se os dois últimos forem válidos, vale dia/mês); valor ilegível vira `ERRO` da linha |
| `observacao` | VARCHAR(500) | Observação livre, preenchida pela importação |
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
`NOTEBOOK`, `DESKTOP`, `IMPRESSORA`, `MONITOR`, `TECLADO`, `MOUSE`, `SWITCH`, `SERVIDOR`, `CELULAR`, `AUTOTRANSFORMADOR`, `CADEADO`, `CAMERA`, `CENTRAL_TELEFONICA`, `CONDICIONADOR_DE_AR`, `CONTROLE_DE_ACESSO`, `DISTRIBUIDOR_OPTICO`, `FIREWALL`, `LEITOR_BIOMETRICO`, `MONITOR_FID`, `NOBREAK`, `RACK`, `STORAGE`, `TBOX`, `TABLET`, `TELEFONE`, `GBIC`, `MOCHILA`, `FID`, `CABO_IDRAC`, `BASE_MONITOR`, `ORELHA_DE_SWITCH`, `FONTE`, `WEBCAM`, `SOM`, `DATACOM`, `DVR`, `GATEWAY`, `PROJETOR`, `OUTRO`.

> O schema é gerado pelo Hibernate com `ddl-auto: update`. Atenção: esse modo **não atualiza** a CHECK constraint de `tipo_equipamento` quando novos valores são adicionados ao enum. Nesse caso, a constraint precisa ser recriada manualmente no banco (`ALTER TABLE ativos DROP CONSTRAINT ativos_tipo_equipamento_check; ALTER TABLE ativos ADD CONSTRAINT ...`), senão o insert falha com erro de violação.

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
- **Erros:** `400` sem fotos, sem matrícula ou sem nenhum ciclo cadastrado; `404` se a matrícula não existir; `500` em falha da IA ou do banco.

### 2. Processar lote de fotos
`POST /api/inventario/processar-lotes`

- **Content-Type:** `multipart/form-data`
- **Parâmetros:** os mesmos de `processar-item`, mas `fotos` recebe **várias** imagens. Todas usam o mesmo colaborador e o mesmo tipo informado.
- **Resposta:**
  - `200 OK` quando todas as fotos foram processadas com sucesso;
  - `207 Multi-Status` quando houve ao menos uma falha.
- **Corpo:** `ProcessarLoteResponse` com `total`, `sucesso`, `falha` e a lista `itens` (cada um com `ok`, `payload` ou `erro`).

### 3. Exportar inventário para Excel
`GET /api/inventario/exportar-excel`: exporta o **ciclo mais recente**.

- **Resposta `200 OK`:** arquivo `inventario_ciclo_{id}.xlsx` (`Content-Disposition: attachment`).
- Gera uma linha por ativo **do ciclo**, com 24 colunas (a coluna SETOR vem do setor do ativo) (matrícula, nome, cargo, setor, equipamento, fabricante, service tag, IMEI, patrimônio, modelo, nº de série, MAC, status, linha corporativa, processador, entre outras). Colunas sem dado correspondente são preenchidas com `N/A` ou valores fixos do layout. NOTA FISCAL, NOTA FISCAL SE, RECEBIDO (`dd/MM/yyyy`) e OBSERVAÇÃO saem com o valor do ativo, ou em branco quando não há.
- Linhas de ativos vindos da importação ganham cor: **amarelo** = só as células que mudaram em relação ao ciclo anterior (`ALTERADO`: matrícula, nome e cargo do novo dono e/ou setor), **laranja** = a linha inteira de um item novo (`NOVO`). Os demais saem sem cor.
- Para exportar um ciclo específico, use `GET /api/inventario/ciclos/{id}/exportar-excel`.

### 4. Ciclos de inventário
Base: `http://localhost:8080/api/inventario/ciclos`

| Método | Rota | Descrição | Respostas |
|---|---|---|---|
| `POST` | `/api/inventario/ciclos` | Cria um ciclo vazio (`{"nome": "..."}`) | `201`, `400` (nome em branco) |
| `GET` | `/api/inventario/ciclos` | Lista os ciclos, com `totalAtivos` de cada um | `200` |
| `GET` | `/api/inventario/ciclos/{id}/ativos?temFoto=` | Lista os ativos do ciclo. `temFoto=false` mostra só os que não têm foto; sem o parâmetro, lista todos | `200`, `404` |
| `GET` | `/api/inventario/ciclos/{id}/exportar-excel` | Planilha do ciclo (`inventario_ciclo_{id}.xlsx`) | `200`, `404` |

- Exemplo para listar os ativos sem foto do ciclo 1: `GET /api/inventario/ciclos/1/ativos?temFoto=false`.

### 5. Colaboradores (CRUD)
Base: `http://localhost:8080/api/colaboradores`. Identificação pela **matrícula**, que é imutável.

| Método | Rota | Descrição | Respostas |
|---|---|---|---|
| `POST` | `/api/colaboradores` | Cadastra um colaborador (`matricula`, `nome`, `cargo` obrigatórios; `setor` opcional) | `201`, `400`, `409` (matrícula ou nome já existentes) |
| `GET` | `/api/colaboradores?nome=&setor=` | Lista; filtros opcionais por nome (parcial) e setor | `200` |
| `GET` | `/api/colaboradores/{matricula}` | Consulta um colaborador | `200`, `404` |
| `PUT` | `/api/colaboradores/{matricula}` | Atualiza `nome`, `cargo` e `setor` (a matrícula da URL é usada; `matricula` do corpo é ignorada) | `200`, `400`, `404`, `409` (nome em uso por outro) |
| `DELETE` | `/api/colaboradores/{matricula}` | Exclui o colaborador | `204`, `404`, `409` (possui ativos vinculados) |

- Para excluir um colaborador com ativos, reatribua ou remova os ativos antes.

### 6. Importar planilha em um ciclo novo
`POST /api/inventario/importacao` (`multipart/form-data`)

| Campo | Tipo | Obrigatório | Descrição |
|---|---|---|---|
| `arquivo` | `.xlsx`/`.xls` | Sim | Planilha com os mesmos cabeçalhos da exportação (`GET /api/inventario/importacao/modelo` baixa um modelo) |
| `cicloId` | número | Sim | Ciclo de **destino**, que deve estar vazio (`409` se já tiver ativos) |
| `cicloOrigemId` | número | Não | Ciclo com o qual comparar. Padrão: o ciclo imediatamente anterior ao destino |
| `simular` | boolean | Não | `true` devolve o relatório sem gravar nada |

A comparação é feita com o ciclo **imediatamente anterior** (maior id menor que o do destino) ou com o `cicloOrigemId`. Atenção: se o ciclo anterior foi preenchido sem fotos (ex.: uma importação anterior), tudo sai como "precisa de foto"; nesse caso informe o ciclo que tem as fotos. A linha é casada por patrimônio (sem zeros à esquerda), service tag, IMEI ou número de série. **Só matrícula (dono) e setor (local) exigem nova foto.** Diferenças nas demais colunas (status, nota fiscal, recebido, observação, fabricante, modelo, processador, IMEI, MAC, etc.) apenas atualizam o dado no ciclo novo, sem tirar a foto nem colorir a linha; elas aparecem em `ajustes`/`ajustesPorCampo`. Só conta como diferença célula preenchida e diferente; célula vazia (ou `N/A`, `-`, `S/N`) mantém o valor anterior. A comparação ignora acento, maiúsculas e espaços repetidos.

| Situação | Resultado no ciclo novo | `status` / `precisaFoto` |
|---|---|---|
| Sem correspondência (item novo) | Criado com `tem_foto=false` | `CRIADO` / sim |
| Existe, sem foto no ciclo anterior | Copiado com `tem_foto=false` | `SEM_FOTO_ANTERIOR` / sim |
| Existe, com mudança de **matrícula ou setor** na planilha | Copiado com as diferenças e `tem_foto=false` | `ATUALIZADO` / sim (`camposAlterados`) |
| Existe, igual e com foto | Copiado com `tem_foto=true` e com os registros de foto (mesmos arquivos em disco) | `INALTERADO` / não |
| No ciclo anterior, ausente da planilha | Não é copiado | lista `naoEncontradosNaPlanilha` |

- **Erros por linha** (`ERRO`, sem interromper as demais): matrícula inexistente (a importação nunca cria colaborador), nome divergente da matrícula, tipo não reconhecido, mais de um ativo do ciclo anterior coincidindo, item repetido na planilha.
- **Resposta:** `ImportacaoResponse` com o ciclo de origem usado (`cicloOrigemId`, `cicloOrigemNome`), um `aviso` quando a origem parece errada, contadores (`criados`, `atualizados`, `semFotoAnterior`, `inalterados`, `precisamFoto`, `erros`), `diferencasPorCampo` (quantas linhas mudaram matrícula ou setor), `dadosAjustados` e `ajustesPorCampo` (outras colunas atualizadas sem exigir foto), `pendencias` (só as linhas que pedem atenção, sem as `INALTERADO`; `camposAlterados` mostra `CAMPO: 'valor antigo' → 'valor da planilha'`) e `naoEncontradosNaPlanilha`.
- Os identificadores únicos são patrimônio, service tag/S/N, IMEI e número de série: qualquer um deles casa a linha com o ciclo anterior. Só o item novo **sem nenhum** deles recebe o service tag `EQUIPAMENTO_SEM_ID_n`.
- Depois, `GET /api/inventario/ciclos/{id}/ativos?temFoto=false` lista o que falta fotografar.

### 7. Enviar foto de um ativo já cadastrado
`POST /api/inventario/ativos/{id}/fotos` (`multipart/form-data`, campo `fotos` com uma ou mais imagens)

Usado para as fotos pedidas pela importação (`GET /api/inventario/ciclos/{id}/ativos?temFoto=false` lista os `id`). **Não usa IA**: o ativo já está identificado, então nada nele é recriado ou reescrito.

- Cada foto é renomeada no padrão `TIPO - PATRIMÔNIO - SERIAL[ - FOTO n].ext`, a partir dos dados do ativo; a numeração `FOTO n` continua a partir das fotos que ele já tem (as novas são **acrescentadas**).
- **Nunca sobrescreve arquivo existente.** Se o nome já existe (por exemplo, a foto do mesmo equipamento no ciclo anterior), a foto nova sai como `... - CICLO n.ext` (e `(2)`, `(3)` se também existir).
- Para cada foto cria um `RegistroInventario` e marca `tem_foto = true`; o ativo sai da lista `temFoto=false`. A cor da exportação (amarelo/laranja) não muda.
- **Resposta `200`:** `FotoAtivoResponse` (`ativoId`, `temFoto`, `nomesArquivos`, `caminhos`, `totalFotos`). **Erros:** `400` sem foto, `404` ativo inexistente.

```bash
curl -X POST http://localhost:8080/api/inventario/ativos/123/fotos \
  -F 'fotos=@/caminho/foto1.jpg' -F 'fotos=@/caminho/foto2.jpg'
```

### 8. Visualizar foto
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
| `exportarExcel` | `GET /exportar-excel` | Gera e devolve a planilha do ciclo mais recente. |
| `anexarFotos` | `POST /ativos/{id}/fotos` | Anexa fotos a um ativo existente, sem IA. |
| `exibirFoto` | `GET /fotos/{nomeArquivo}` | Localiza a foto no diretório de armazenamento e a devolve. |

### Controller: `CicloInventarioController`
| Método | Rota | Descrição |
|---|---|---|
| `criar` / `listar` | `/api/inventario/ciclos` | Cria e lista ciclos, delegando a `CicloInventarioService`. |
| `listarAtivos` | `GET /api/inventario/ciclos/{id}/ativos` | Lista os ativos do ciclo, com filtro opcional `temFoto`. |
| `exportarExcel` | `GET /api/inventario/ciclos/{id}/exportar-excel` | Planilha de um ciclo específico. |

### Controller: `ColaboradorController`
| Método | Rota | Descrição |
|---|---|---|
| `criar` / `listar` / `buscarPorMatricula` / `atualizar` / `excluir` | `/api/colaboradores` | CRUD de colaboradores, delegando a `ColaboradorService`. |

### Service: `InventarioService`
| Método | Descrição |
|---|---|
| `processarItem(CadastroItemRequest)` | Fluxo completo de cadastro no ciclo mais recente: IA, tipo, colaborador, ativo, fotos, `tem_foto` e registros. Transacional. |
| `processarLote(CadastroLoteRequest)` | Chama `processarItem` para cada foto, isolando falhas e contabilizando totais. |
| `anexarFotos(ativoId, fotos)` | Anexa fotos a um ativo existente (sem IA): renomeia, grava sem sobrescrever, registra e marca `tem_foto`. Transacional. |
| `exportarExcel(Long cicloId)` | Monta a planilha dos ativos do ciclo com Apache POI. |

### Controller: `ImportacaoController`
| Método | Rota | Descrição |
|---|---|---|
| `importar` | `POST /api/inventario/importacao` | Importa a planilha em um ciclo vazio (`simular` opcional). |
| `modelo` | `GET /api/inventario/importacao/modelo` | Baixa a planilha modelo. |

### Service: `ImportacaoPlanilhaService`
| Método | Descrição |
|---|---|
| `importar(arquivo, cicloId, simular)` | Lê a planilha, compara cada linha com o ciclo anterior e cria os ativos do ciclo novo conforme a tabela da seção 6. Transacional. |
| `gerarModelo()` | Planilha vazia só com os cabeçalhos. |

### Service: `CicloInventarioService`
| Método | Descrição |
|---|---|
| `criar(nome)` | Cria um ciclo vazio. Nome em branco gera `400`. |
| `listar()` | Lista os ciclos com a contagem de ativos. |
| `buscar(id)` | Retorna o ciclo ou `404`. |
| `buscarAtual()` | Retorna o ciclo mais recente. |
| `listarAtivos(cicloId, temFoto)` | Lista os ativos do ciclo; `temFoto` nulo traz todos. |

### Componente: `CicloInicialInicializador` (`ApplicationRunner`)
Roda na subida da aplicação. Se não houver nenhum ciclo, cria o ciclo inicial e vincula todos os ativos existentes a ele. Depois preenche `tem_foto` nos ativos que ainda não têm o valor, marcando `true` onde já há registros de foto. Não repete o trabalho em execuções seguintes.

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
| `resolverNomeLivre(nome, cicloId)` | Se o nome já existe em disco, devolve `... - CICLO n.ext` (e `(2)`, `(3)`...), para nunca sobrescrever foto de outro ciclo. |
| `salvarFoto(file, nomeFinal)` | Copia o arquivo para o diretório de destino, substituindo se já existir. |
| `getDiretorioDestino()` | Retorna o diretório de armazenamento. |

### Repositories (Spring Data JPA)
| Interface | Consultas personalizadas |
|---|---|
| `AtivoRepository` | `existsByColaboradorId`, `findByPatrimonio`, `findByServiceTagSerialIgnoreCase`, `findByImei1`, `findByColaboradorMatricula`, `findByTipoEquipamento`, `findByCicloId`, `findByTemFotoIsNull`, `buscarExistentes(cicloId, patrimonio, serviceTag, imei1)` (`@Query`, restrito ao ciclo, retorna todas as linhas que coincidam). |
| `ColaboradorRepository` | `findByMatricula`, `existsByMatricula`, `findByNomeContainingIgnoreCase`, `findBySetorIgnoreCase`, `findByNomeIgnoreCase`. |
| `CicloInventarioRepository` | `findTopByOrderByIdDesc` (ciclo mais recente), `findTopByIdLessThanOrderByIdDesc` (ciclo anterior a um id). |
| `SetorRepository` | `findByNomeIgnoreCase`. |
| `RegistroInventarioRepository` | `findByAtivoIdOrderByCriadoEmDesc`, `findTop50ByOrderByCriadoEmDesc`, `findAtivoIdsComRegistro` (usado na migração de `tem_foto`). |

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

Para subir em outra porta ou apontar para outro banco, use variáveis de ambiente, por exemplo: `SERVER_PORT=8081 SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/inventario_teste ./mvnw spring-boot:run`.

### Testes

```bash
./mvnw test
```

Somente o teste de contexto (`InventarioApplicationTests`, `@SpringBootTest`) usa o PostgreSQL. Os demais usam Mockito ou `@WebMvcTest`. Para não rodar o teste de contexto no banco real, aponte para um banco de teste:

```bash
./mvnw test -Dspring.datasource.url=jdbc:postgresql://localhost:5432/inventario_teste
```

Hoje são 72 testes (serviços com Mockito, controllers com `@WebMvcTest` e o teste de contexto).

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
- **Ciclos:** a base de ativos é por ciclo (`ativos.ciclo_id`), em vez de um histórico de alterações. Isso evita que uma nova foto sobrescreva a linha de um ciclo anterior. Por isso, toda busca de ativo no fluxo de cadastro é restrita ao ciclo.
- **Pendências:**
  - Não há migrations versionadas (Flyway/Liquibase). Com `ddl-auto: update`, o backfill acima é manual, e as constraints de enum precisam de ajuste manual (ver a seção de modelo de dados).
  - `localizacao` em `registros_inventario` ainda não é usada.
  - A importação é só para ciclo novo. Edição individual (`PATCH` de ativo) e em lote ainda não foram implementadas.
  - Envio de fotos de vários ativos de uma vez (identificando o ativo pelo nome do arquivo) ainda não foi implementado; hoje é uma chamada por ativo.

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
