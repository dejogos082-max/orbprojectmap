# Aprimoramento Visual, Cache Inicial, Performance e Água Animada — ORBE

Este plano eleva a estabilidade de FPS (especialmente no modo Ultra e na visão global), implementa um sistema real de cache inicial versionado e carregamento híbrido por tiles regionais HD, restaura animações fluidas na água preservando integralmente sua aparência atual e corrige nitidez de terreno, Antártida e fronteiras — mantendo 100% das funcionalidades e a arquitetura nativa Android existente.

## Revisão do Usuário e Decisões Críticas

> [!IMPORTANT]
> **Alinhamento arquitetural (Auditoria Fase 1)**: O projeto ORBE atual opera 100% em **Android nativo** (Kotlin, Jetpack Compose, AGSL `RuntimeShader` e `RenderNode` por hardware), sem runtime Godot embarcado. Seguindo a diretriz de não misturar engines nem reescrever o projeto, todas as melhorias de cache, streaming de tiles, shaders de água, relevo, ciclo de vida e performance serão aplicadas diretamente na stack nativa atual, sem alterar workflows de GitHub Actions nem configurações de distribuição.

- **Aberturas com cache válido (Confirmado)**: **Entrada quase instantânea** — o carregamento detalhado por etapas aparece apenas na primeira abertura ou reconstrução de cache; nas aberturas seguintes o cache validado é carregado diretamente com transição suave.
- **Animação restaurada da água (Confirmado)**: **Ondas e correntes fluidas e claramente perceptíveis**, preservando exatamente a paleta azul-marinho profunda, batimetria costeira e textura orgânica atuais (sem bolinhas nem manchas ciano).
- **Nuvens sobre o oceano (Confirmado)**: **Reduzir bastante para deixar o oceano limpo**, mantendo apenas um véu atmosférico extremamente leve no zoom global aberto.

---

## 1. Visão Geral e Diagnóstico dos Gargalos

A auditoria do código atual identificou as causas raízes exatas dos problemas relatados:

- **Queda severa de FPS no Ultra e visão global**: durante pan e zoom, a renderização atual executava recorte vetorial por caminho complexo (`clipPath` sobre todos os 177 países), misturava detalhe de terreno com modo `OVERLAY` (que força camada offscreen de tela inteira) e redesenhava dezenas de polígonos de tonalidade individual a cada movimentação.
- **Borramento no zoom próximo**: o planeta inteiro era assado em uma única textura global (`1800×938` no Ultra), esticando poucos pixels quando o usuário aproxima em países ou regiões.
- **Água quase estática e manchas no oceano**: a velocidade de deslocamento no shader de oceano era muito baixa no zoom global, enquanto a camada de nuvens sobrepunha manchas esbranquiçadas sobre a água.
- **Antártida com aspecto esticado**: a textura polar usava amostragem linear horizontal sobre a projeção, esticando o gelo perto do Polo Sul, com relevo insuficiente.
- **Fronteiras pesadas**: a linha costeira recebia três traços empilhados (sombra, borda nacional e contorno costeiro) com alta opacidade.
- **Sem cache persistente de texturas**: a batimetria e o relevo eram recalculados do zero em toda abertura do aplicativo.

---

## 2. Experiência do Usuário e Direção Visual

- **Inicialização de Primeira Abertura (estilo jogos modernos)**:
  - Tela de preparação cartográfica coerente com a identidade ORBE (fundo azul-marinho abissal, acentos dourados e tipografia limpa) exibindo progresso real por etapa concluída: validação de memória e cache → geometria geográfica → texturas base e shaders → batimetria e relevo global → aquecimento inicial.
  - Nas aberturas subsequentes com cache válido: validação rápida por checksum/versão e entrada imediata no mapa interativo.
- **Oceano Vivo e Limpo**:
  - Preserva integralmente o azul-marinho profundo, a batimetria costeira real e a textura base orgânica.
  - Restaura correntes e ondulações multi-escala fluidas e perceptíveis em zoom global e próximo, com brilho especular marinho suave, sem bordas de tiling, sem pontos e com compensação polar.
  - Camada de nuvens reduzida drasticamente (~75% menos opacidade) para eliminar manchas sobre o mar.
- **Terreno Nítido em Qualquer Zoom, Antártida Natural e Fronteiras Finas**:
  - Ao aproximar o mapa, tiles regionais HD entram suavemente sobre a base global (equivalente a resolução mundial `4096×2048` nas áreas vistas, sem sobrecarregar a RAM).
  - Antártida com mapeamento polar sem estiramento horizontal, relevo glacial realista (Península Antártica, Cadeia Transantártica, platô oriental e plataformas de gelo Ross/Filchner-Ronne) e sombreamento suave.
  - Fronteiras nacionais afinadas e discretas no estado normal, contorno costeiro limpo de traço único e destaque dourado claro no país selecionado.
- **HUD e Diagnóstico Preservados**:
  - Nenhuma alteração destrutiva no layout ou fluxo da HUD. O painel de diagnóstico recolhido no canto superior direito ganha indicadores reais de estado/tamanho do cache e ação segura **"Reconstruir cache"** (que limpa apenas cache derivado sem tocar em configurações).

---

## 3. Decisões Técnicas e Trade-Offs

- **Eliminação de `clipPath` e `PorterDuff.Mode.OVERLAY` em tempo real**
  - *Abordagem escolhida*: Pré-mascarar as costas com anti-aliasing no canal alfa durante o bake do relevo global e dos tiles HD, incorporando também a variação tonal sutil entre países e o detalhe topográfico fino diretamente nos tiles.
  - *Por quê*: Reduz o custo de desenho dos continentes a poucos `drawBitmap` puros na GPU, eliminando a rasterização de máscara vetorial e camadas offscreen por frame — ganho massivo de estabilidade de FPS no Ultra e visão global.
- **Estratégia Híbrida de Memória (Base Global + Tiles Regionais `8×4` com LRU)**
  - *Abordagem escolhida*: Manter em RAM apenas o núcleo inicial (vetores, texturas base mipmapped, batimetria e relevo global) e gerar/carregar sob demanda tiles regionais HD (`512×512`) com fila priorizada pela câmera, pré-carregamento na direção do movimento e despejo LRU calibrado via `ActivityManager` e `ComponentCallbacks2`.
  - *Por quê*: Garante nitidez elevada em zoom próximo sem jamais carregar o planeta inteiro em alta resolução na RAM nem travar a interface.
- **Cache Persistente Atômico em `cacheDir` com Manifesto e CRC32**
  - *Abordagem escolhida*: Persistir artefatos derivados compactados com cabeçalho binário + manifesto JSON versionado (`schemaVersion`, `appVersionCode`, fingerprint do dataset e CRC32 por entrada), gravando sempre em `.tmp` e renomeando atomicamente após validação.
  - *Por quê*: Resiste a fechamento abrupto, falta de espaço, corrupção parcial e atualizações de versão, reconstruindo apenas o necessário.
- **Gestão de Ciclo de Vida Android**
  - *Abordagem escolhida*: Suspender o relógio VSync das animações de água/nuvens em `ON_PAUSE`/`ON_STOP` e retomar sem salto temporal em `ON_RESUME`, além de liberar tiles LRU em eventos `onTrimMemory`.
  - *Por quê*: Evita consumo desnecessário de bateria, aquecimento e risco de encerramento em segundo plano.

---

## 4. Arquitetura Técnica e Fluxo de Dados *(Referência Técnica)*

### Arquitetura Híbrida de Cache, Streaming e Renderização

```text
┌────────────────────────────────────────────────────────────────────────────┐
│                           INICIALIZAÇÃO DO ORBE                            │
│  [1] Orçamento RAM (ActivityManager) + Validação Manifesto/CRC32 em disco  │
│  [2] GeoJSON/Fronteiras  ──►  [3] Texturas Base + Shaders AGSL             │
│  [4] Batimetria & Relevo Global (carrega do cache OU assa + grava .tmp)    │
│  [5] Warm-up inicial     ──►  Mapa Interativo (entrada imediata c/ cache)  │
└────────────────────────────────────┬───────────────────────────────────────┘
                                     ▼
┌──────────────────────┐    ┌────────────────────────┐    ┌──────────────────┐
│  CACHE PERSISTENTE   │◄──►│   MOTOR HÍBRIDO RAM    │◄──►│   RENDERER GPU   │
│  (cacheDir privado)  │    │                        │    │  (60–120 FPS)    │
│                      │    │ • Núcleo fixo:         │    │ 1. Oceano AGSL   │
│ • cache_manifest.json│    │   vetores, batimetria, │    │    animado multi-│
│ • bathymetry.orb     │    │   relevo global        │    │    escala        │
│ • terrain_q{0..2}.orb│    │ • Cache LRU de Tiles   │    │ 2. Relevo global │
│ • tiles/r_c_q.orb    │    │   Regionais HD (8×4)   │    │    + Tiles HD    │
│   (escrita atômica   │    │ • Fila prioritária +   │    │    (sem clipPath)│
│    + CRC32 + versão) │    │   prefetch por pan     │    │ 3. Fronteiras    │
│                      │    │ • Trim via Lifecycle/  │    │    finas (cache) │
│                      │    │   ComponentCallbacks2  │    │ 4. Labels estáv. │
└──────────────────────┘    └────────────────────────┘    └──────────────────┘
```

### Estratégia de Validação e Testes (Fase 7)

- **Compilação Android Debug completa**: validação completa do APK sem regressões.
- **Suíte automatizada local (Robolectric / JVM)**:
  - Primeira inicialização sem cache (criação atômica, manifesto válido e progresso real por etapa).
  - Segunda inicialização com cache válido (acerto de cache e carregamento incremental rápido).
  - Recuperação automática de cache corrompido ou parcialmente gravado (remove apenas entradas inválidas e reconstrói).
  - Invalidação por atualização de versão de esquema / dataset.
  - Pressão de memória (`trimMemory`) e política LRU de tiles regionais sem perda do núcleo global.
  - Integridade funcional de projeção, regiões polares/Antártida, busca PT/EN, seleção com enclaves e troca entre `Auto`/`Ultra`/`Alto`/`Leve`.
- **Limitação transparente do ambiente**: como este ambiente não possui emulador/ADB nem dispositivo físico acoplado, a medição final de FPS/GPU em hardware real (60–120 Hz) será claramente indicada no relatório final para conferência no aparelho, enquanto os tempos de inicialização, cache, memória e lógica serão medidos e verificados diretamente na execução real dos testes.
