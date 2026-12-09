package com.example.simulation

import kotlin.math.max

/**
 * Focused, configurable Stage 3 catalog of 8 functional Public Policies.
 *
 * Every policy has a stable policyId, owning MinistryId, GDP-scaled upfront and monthly recurring
 * costs, clear duration/cooldown rules, auditable requirements, and bounded gradual effects.
 */
object GovernmentCatalog {

    val policies: List<PublicPolicyDefinition> = listOf(
        PublicPolicyDefinition(
            policyId = "policy_health_investment",
            namePt = "Investimento em Saúde Pública",
            descriptionPt = "Amplia atendimento básico e manutenção hospitalar, fortalecendo aprovação popular e produtividade gradual.",
            ministryId = MinistryId.HEALTH,
            upfrontCostGdpMonthShare = 0.012,
            upfrontCostFloorMillions = 1.5,
            recurringCostGdpMonthShare = 0.0085,
            durationMonths = 12,
            cooldownMonths = 3,
            requirements = PolicyRequirements(
                minTreasuryRatioOfUpfront = 1.0,
                maxDebtToGdpRatio = 2.20
            ),
            effects = PolicyEffectProfile(
                annualRealGrowthDelta = 0.0020,
                monthlyApprovalDelta = 0.65,
                monthlyStabilityDelta = 0.25,
                summaryPt = "+0,65 aprov./mês · +0,25 estab./mês · +0,2% PIB real/ano"
            )
        ),
        PublicPolicyDefinition(
            policyId = "policy_education_program",
            namePt = "Programa Nacional de Educação",
            descriptionPt = "Financia capacitação técnica e escolas públicas, elevando gradualmente o potencial de crescimento real.",
            ministryId = MinistryId.EDUCATION,
            upfrontCostGdpMonthShare = 0.014,
            upfrontCostFloorMillions = 1.5,
            recurringCostGdpMonthShare = 0.0080,
            durationMonths = 18,
            cooldownMonths = 4,
            requirements = PolicyRequirements(
                minTreasuryRatioOfUpfront = 1.0,
                maxDebtToGdpRatio = 2.10
            ),
            effects = PolicyEffectProfile(
                annualRealGrowthDelta = 0.0045,
                monthlyApprovalDelta = 0.45,
                monthlyStabilityDelta = 0.20,
                summaryPt = "+0,45% PIB real/ano · +0,45 aprov./mês · +0,20 estab./mês"
            )
        ),
        PublicPolicyDefinition(
            policyId = "policy_infra_maintenance",
            namePt = "Plano de Manutenção de Infraestrutura",
            descriptionPt = "Conserva rodovias, portos e redes logísticas existentes para sustentar a atividade produtiva.",
            ministryId = MinistryId.INFRASTRUCTURE_TRANSPORT,
            upfrontCostGdpMonthShare = 0.016,
            upfrontCostFloorMillions = 2.0,
            recurringCostGdpMonthShare = 0.0090,
            durationMonths = 12,
            cooldownMonths = 3,
            requirements = PolicyRequirements(
                minTreasuryRatioOfUpfront = 1.0,
                maxDebtToGdpRatio = 2.20
            ),
            effects = PolicyEffectProfile(
                annualRealGrowthDelta = 0.0040,
                annualInflationDelta = -0.0015,
                monthlyStabilityDelta = 0.30,
                summaryPt = "+0,40% PIB real/ano · -0,15% inflação · +0,30 estab./mês"
            )
        ),
        PublicPolicyDefinition(
            policyId = "policy_production_incentive",
            namePt = "Incentivo à Produção Nacional",
            descriptionPt = "Oferece crédito produtivo e apoio setorial para estimular a oferta interna e recursos nacionais.",
            ministryId = MinistryId.ECONOMY_FINANCE,
            upfrontCostGdpMonthShare = 0.015,
            upfrontCostFloorMillions = 2.0,
            recurringCostGdpMonthShare = 0.0075,
            durationMonths = 12,
            cooldownMonths = 3,
            requirements = PolicyRequirements(
                minTreasuryRatioOfUpfront = 1.0,
                maxDebtToGdpRatio = 1.85,
                minStability = 35.0
            ),
            effects = PolicyEffectProfile(
                annualRealGrowthDelta = 0.0055,
                annualInflationDelta = 0.0020,
                allResourcesProductionBonus = 0.012,
                monthlyApprovalDelta = 0.25,
                summaryPt = "+0,55% PIB real/ano · +1,2% produção recursos · +0,20% inflação"
            )
        ),
        PublicPolicyDefinition(
            policyId = "policy_admin_efficiency",
            namePt = "Eficiência Administrativa",
            descriptionPt = "Digitaliza processos e reduz desperdícios na máquina pública após investimento inicial de implantação.",
            ministryId = MinistryId.PUBLIC_ADMINISTRATION,
            upfrontCostGdpMonthShare = 0.018,
            upfrontCostFloorMillions = 2.0,
            recurringCostGdpMonthShare = 0.0025,
            durationMonths = 18,
            cooldownMonths = 4,
            requirements = PolicyRequirements(
                minTreasuryRatioOfUpfront = 1.0,
                minStability = 40.0
            ),
            effects = PolicyEffectProfile(
                revenueComplianceDelta = 0.025,
                adminExpenseReduction = 0.09,
                monthlyStabilityDelta = 0.45,
                summaryPt = "-9% despesa adm. · +2,5% efic. arrecadação · +0,45 estab./mês"
            )
        ),
        PublicPolicyDefinition(
            policyId = "policy_employment_support",
            namePt = "Programa de Apoio ao Emprego",
            descriptionPt = "Sustenta renda e recolocação profissional com efeito gradual positivo sobre aprovação e consumo.",
            ministryId = MinistryId.ECONOMY_FINANCE,
            upfrontCostGdpMonthShare = 0.010,
            upfrontCostFloorMillions = 1.5,
            recurringCostGdpMonthShare = 0.0095,
            durationMonths = 12,
            cooldownMonths = 3,
            requirements = PolicyRequirements(
                minTreasuryRatioOfUpfront = 1.0,
                maxDebtToGdpRatio = 2.00,
                incompatiblePolicyIds = setOf("policy_fiscal_containment")
            ),
            effects = PolicyEffectProfile(
                annualRealGrowthDelta = 0.0025,
                annualInflationDelta = 0.0015,
                monthlyApprovalDelta = 0.80,
                monthlyStabilityDelta = 0.35,
                summaryPt = "+0,80 aprov./mês · +0,35 estab./mês · +0,25% PIB real/ano"
            )
        ),
        PublicPolicyDefinition(
            policyId = "policy_energy_expansion",
            namePt = "Expansão Energética Sustentável",
            descriptionPt = "Amplia a geração de energia nacional, reforçando estoques energéticos e aliviando custos de produção.",
            ministryId = MinistryId.ENERGY_ENVIRONMENT,
            upfrontCostGdpMonthShare = 0.018,
            upfrontCostFloorMillions = 2.0,
            recurringCostGdpMonthShare = 0.0070,
            durationMonths = 18,
            cooldownMonths = 4,
            requirements = PolicyRequirements(
                minTreasuryRatioOfUpfront = 1.0,
                maxDebtToGdpRatio = 2.10
            ),
            effects = PolicyEffectProfile(
                annualRealGrowthDelta = 0.0030,
                annualInflationDelta = -0.0025,
                energyProductionBonus = 0.032,
                monthlyStabilityDelta = 0.20,
                summaryPt = "+3,2% prod. energia/mês · -0,25% inflação · +0,30% PIB real/ano"
            )
        ),
        PublicPolicyDefinition(
            policyId = "policy_fiscal_containment",
            namePt = "Contenção Fiscal de Gastos",
            descriptionPt = "Aplica teto operacional em despesas administrativas e custeio sem custo recorrente, com desgaste moderado de aprovação.",
            ministryId = MinistryId.ECONOMY_FINANCE,
            upfrontCostGdpMonthShare = 0.0,
            upfrontCostFloorMillions = 0.0,
            recurringCostGdpMonthShare = 0.0,
            durationMonths = null,
            cooldownMonths = 2,
            canBeDeactivatedEarly = true,
            requirements = PolicyRequirements(
                minTreasuryRatioOfUpfront = 0.0,
                incompatiblePolicyIds = setOf("policy_employment_support")
            ),
            effects = PolicyEffectProfile(
                annualRealGrowthDelta = -0.0020,
                annualInflationDelta = -0.0020,
                adminExpenseReduction = 0.11,
                otherExpenseReduction = 0.12,
                monthlyApprovalDelta = -0.55,
                monthlyStabilityDelta = 0.30,
                summaryPt = "-11% despesa adm. · -12% outras desp. · -0,55 aprov./mês"
            )
        ),
        PublicPolicyDefinition(
            policyId = "policy_public_order_modernization",
            namePt = "Modernização da Segurança Pública",
            descriptionPt = "Integra inteligência policial, patrulhamento preventivo e resposta rápida urbana, elevando estabilidade e confiança social.",
            ministryId = MinistryId.INTERNAL_SECURITY,
            upfrontCostGdpMonthShare = 0.013,
            upfrontCostFloorMillions = 1.5,
            recurringCostGdpMonthShare = 0.0075,
            durationMonths = 12,
            cooldownMonths = 3,
            requirements = PolicyRequirements(
                minTreasuryRatioOfUpfront = 1.0,
                maxDebtToGdpRatio = 2.20
            ),
            effects = PolicyEffectProfile(
                monthlyApprovalDelta = 0.45,
                monthlyStabilityDelta = 0.70,
                summaryPt = "+0,70 estab./mês · +0,45 aprov./mês · reforço da ordem pública"
            )
        ),
        PublicPolicyDefinition(
            policyId = "policy_anticorruption_transparency",
            namePt = "Integridade e Combate à Corrupção",
            descriptionPt = "Amplia auditorias digitais, controle interno e transparência fiscal, reduzindo perdas administrativas e elevando legitimidade.",
            ministryId = MinistryId.INTERNAL_SECURITY,
            upfrontCostGdpMonthShare = 0.011,
            upfrontCostFloorMillions = 1.2,
            recurringCostGdpMonthShare = 0.0035,
            durationMonths = 18,
            cooldownMonths = 4,
            requirements = PolicyRequirements(
                minTreasuryRatioOfUpfront = 1.0,
                minStability = 30.0
            ),
            effects = PolicyEffectProfile(
                revenueComplianceDelta = 0.022,
                adminExpenseReduction = 0.06,
                monthlyApprovalDelta = 0.50,
                monthlyStabilityDelta = 0.55,
                summaryPt = "+0,55 estab./mês · +0,50 aprov./mês · +2,2% efic. arrecadação"
            )
        ),
        PublicPolicyDefinition(
            policyId = "policy_defense_modernization",
            namePt = "Modernização das Forças Armadas",
            descriptionPt = "Atualiza equipamentos, radares e doutrina conjunta, fortalecendo dissuasão estratégica e base industrial de defesa.",
            ministryId = MinistryId.DEFENSE,
            upfrontCostGdpMonthShare = 0.020,
            upfrontCostFloorMillions = 2.5,
            recurringCostGdpMonthShare = 0.0105,
            durationMonths = 18,
            cooldownMonths = 4,
            requirements = PolicyRequirements(
                minTreasuryRatioOfUpfront = 1.0,
                maxDebtToGdpRatio = 2.05
            ),
            effects = PolicyEffectProfile(
                annualRealGrowthDelta = 0.0020,
                monthlyApprovalDelta = 0.25,
                monthlyStabilityDelta = 0.65,
                summaryPt = "+0,65 estab./mês · +0,25 aprov./mês · +0,20% PIB industrial/ano"
            )
        ),
        PublicPolicyDefinition(
            policyId = "policy_border_surveillance",
            namePt = "Vigilância Integrada de Fronteiras",
            descriptionPt = "Implanta monitoramento satelital e patrulha fronteiriça terrestre/marítima, reduzindo contrabando e elevando segurança soberana.",
            ministryId = MinistryId.DEFENSE,
            upfrontCostGdpMonthShare = 0.014,
            upfrontCostFloorMillions = 1.8,
            recurringCostGdpMonthShare = 0.0065,
            durationMonths = 12,
            cooldownMonths = 3,
            requirements = PolicyRequirements(
                minTreasuryRatioOfUpfront = 1.0,
                maxDebtToGdpRatio = 2.20
            ),
            effects = PolicyEffectProfile(
                revenueComplianceDelta = 0.015,
                monthlyApprovalDelta = 0.20,
                monthlyStabilityDelta = 0.55,
                summaryPt = "+0,55 estab./mês · +1,5% arrecadação alfandegária · fronteiras seguras"
            )
        )
    )

    private val byId: Map<String, PublicPolicyDefinition> = policies.associateBy { it.policyId }

    fun getById(policyId: String?): PublicPolicyDefinition? = if (policyId != null) byId[policyId] else null

    fun policiesForMinistry(ministryId: MinistryId): List<PublicPolicyDefinition> =
        policies.filter { it.ministryId == ministryId }

    /**
     * Computes transparent, GDP-scaled upfront and monthly recurring costs in millions of OB$.
     * When [political] is provided, applies Stage 5's bounded governance friction/bonus multiplier
     * ([0.92x..1.25x], 1.00x in the neutral [48..72] governance band) to upfront implementation cost.
     */
    fun quoteCosts(
        policy: PublicPolicyDefinition,
        economy: EconomyState,
        political: PoliticalState? = null
    ): PolicyCostQuote {
        val monthlyGdp = max(economy.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
        val upfrontMult = if (political != null) {
            PoliticalSystem.computeGovernanceModifiers(political).policyUpfrontCostMultiplier
        } else {
            1.0
        }
        val upfront = if (policy.upfrontCostGdpMonthShare <= 0.0) {
            0.0
        } else {
            max(policy.upfrontCostFloorMillions, monthlyGdp * policy.upfrontCostGdpMonthShare) * upfrontMult
        }
        val recurring = if (policy.recurringCostGdpMonthShare <= 0.0) {
            0.0
        } else {
            max(0.25, monthlyGdp * policy.recurringCostGdpMonthShare)
        }
        return PolicyCostQuote(
            upfrontCost = upfront,
            monthlyRecurringCost = recurring
        )
    }

    /**
     * Validates whether a policy can currently be enacted for the given country state.
     * Always re-executed authoritatively inside SimulationEngine on confirmation.
     */
    fun validateActivation(
        policy: PublicPolicyDefinition,
        country: CountrySimState
    ): PolicyValidationResult {
        val gov = country.government
        val econ = country.economy
        val quote = quoteCosts(policy, econ, gov.political)
        val reasons = ArrayList<String>(4)

        if (!country.isPlayerCountry) {
            reasons.add("Apenas o governo controlado pelo jogador pode aprovar políticas.")
        }
        if (gov.activePolicies.any { it.policyId == policy.policyId }) {
            reasons.add("Esta política já está ativa.")
        }
        val cd = gov.policyCooldowns[policy.policyId] ?: 0
        if (cd > 0) {
            reasons.add("Em recarga por mais $cd ${if (cd == 1) "mês" else "meses"}.")
        }
        val requiredTreasury = quote.upfrontCost * policy.requirements.minTreasuryRatioOfUpfront
        if (requiredTreasury > 0.0 && econ.treasury + 1e-6 < requiredTreasury) {
            reasons.add("Tesouro insuficiente (necessário ${EconomyConfig.formatOrbes(requiredTreasury)}).")
        }
        policy.requirements.maxDebtToGdpRatio?.let { maxDebt ->
            if (econ.debtToGdpRatio > maxDebt) {
                val pct = (maxDebt * 100.0).toInt()
                reasons.add("Dívida pública acima do limite permitido ($pct% do PIB).")
            }
        }
        policy.requirements.minStability?.let { minStab ->
            if (gov.stability + 1e-6 < minStab) {
                reasons.add("Requer estabilidade mínima de ${minStab.toInt()}/100.")
            }
        }
        policy.requirements.minApproval?.let { minApp ->
            if (gov.approvalRating + 1e-6 < minApp) {
                reasons.add("Requer aprovação mínima de ${minApp.toInt()}/100.")
            }
        }
        val activeIds = gov.activePolicyIds
        for (incompId in policy.requirements.incompatiblePolicyIds) {
            if (incompId in activeIds) {
                val otherName = getById(incompId)?.namePt ?: incompId
                reasons.add("Incompatível com \"$otherName\" ativa.")
            }
        }

        return PolicyValidationResult(
            canActivate = reasons.isEmpty(),
            blockingReasons = reasons,
            costQuote = quote
        )
    }
}
