# ORBE — Mapa Mundial Interativo (Android)

Aplicativo Android nativo em Kotlin e Jetpack Compose portado do projeto original ORBE (Godot 4).

## Recursos
- **Projeção Natural Earth 1** com cálculo inverso exato de latitude e longitude (`GeoMath`).
- **Fronteiras Natural Earth** carregadas e armazenadas em cache local, com mapa base integrado para abertura instantânea offline.
- **Índice espacial por parte de polígono** (`CountryIndex`) com suporte a furos (enclaves) e desempate por menor área.
- **Oceano animado e nuvens volumétricas** portados para shaders AGSL (`RuntimeShader`) no Android 13+, com fallback suave para versões anteriores.
- **Navegação fluida**: arrastar, pinça para zoom, botões `+`/`−`, botão **Mundo**, busca de países sem diferenciação de acentos e ficha detalhada com capital, população e área.
