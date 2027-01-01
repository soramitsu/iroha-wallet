import Foundation
import WalletCore

public enum SampleData {
  /// Published BIP39 test phrases. Never send anything to these accounts.
  public static let phrases = [
    "abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon abandon about",
    "legal winner thank year wave sausage worth useful legal winner thank yellow",
  ]

  /// The accounts of those two phrases, without their network's four letters.
  static let accountBodies = [
    "c5785e1865b708938aff8161d573006496663b1aa10834e396dc566869a2c66a":
      "QｹﾕRｽﾓaﾍdXﾖXBwﾈﾇiPgSrｾｳhﾖﾁhgﾅﾚvﾀｱｴ33ﾙﾆﾔｺsｾNy5dﾁ2ｳJｽwｺﾎpfｼdW7VF8WY",
    "c6f2ac5598970c79633714d3eb5c34d7bfc3e92da58c7354b37996d9a4af3ab2":
      "QｺDrDHAヱrJｾEﾌｻﾅhﾇQﾌo8pXﾅﾌqqGeｱﾊﾐrｵｻｼqJｽDｳﾀｦEｷﾕ4ﾜﾖa3otｦ92Crｾ7FFDM6",
  ]

  public static let people = [
    "testQﾌｸﾐKﾊsVmﾐｴdUﾖGヰﾚﾎ4mﾌﾚRｴiｼCﾛgUynTqﾌZﾀhSﾋAzhUﾇBZoQTﾐｾVkﾅﾐﾑfQKEGDVE",
    "testQｹﾇsﾏ4ﾋKｻﾌﾐBﾍﾛｸhXRﾂﾜi6wﾄ4ThjCﾐｺJpﾛqtｹmb36MgﾂSiﾓaﾙﾄﾃiK3ｴﾘﾌﾒｸGUN8R7",
    "testQｹﾙｷSﾊqxﾕKeJﾒeqQ8ﾄVｼRﾔAﾅMﾓLｼﾖｼMﾔｿHoﾃﾋﾇｼｱｷjﾅmﾃFvｸﾅ76ﾛuｦbX7sｼJWYD1D",
  ]

  /// A vault with two wallets, ready to look at.
  public static func vault() -> MemoryVault {
    let vault = MemoryVault()
    for (index, name) in ["Everyday", "Savings"].enumerated() {
      guard let phrase = try? RecoveryPhrase(phrases[index]), let key = try? phrase.publicKey()
      else { continue }
      let created = Date(timeIntervalSince1970: 1_780_000_000 + Double(index))
      try? vault.add(SavedWallet(name: name, publicKey: key, createdAt: created), signingKey: phrase.signingKey())
    }
    return vault
  }

  static func amount(_ text: String) -> TokenAmount { TokenAmount(canonical: text)! }

  public static let height: UInt64 = 1_048_213
  static let points = "4cuvDVPuLBKJyN6dPbRQhmLh68sU"
  static let coupon = "61CtjvNd9T3THAR65GsMVHr82Bjc"

  static let holdings = [
    Holding(assetID: AssetID.xor, quantity: amount("12480.5072")),
    Holding(assetID: points, quantity: amount("3200")),
    Holding(assetID: coupon, dataspace: 3, quantity: amount("18.25")),
  ]

  static func activity(page: Int) -> [ActivityItem] {
    struct Row {
      let direction: ActivityItem.Direction
      let status: ActivityItem.Status
      let person: Int
      let asset: String
      let amount: String
      let hoursAgo: Double

      init(
        _ direction: ActivityItem.Direction, _ status: ActivityItem.Status, _ person: Int,
        _ asset: String, _ amount: String, _ hoursAgo: Double
      ) {
        self.direction = direction
        self.status = status
        self.person = person
        self.asset = asset
        self.amount = amount
        self.hoursAgo = hoursAgo
      }
    }
    let rows =
      page == 0
      ? [
        Row(.incoming, .confirmed, 0, AssetID.xor, "250", 0.4),
        Row(.outgoing, .pending, 1, AssetID.xor, "18.75", 1),
        Row(.outgoing, .confirmed, 2, points, "40", 26),
        Row(.outgoing, .rejected, 1, AssetID.xor, "9000", 30),
        Row(.incoming, .confirmed, 2, AssetID.xor, "1200.5", 52),
        Row(.incoming, .confirmed, 0, points, "500", 75),
      ]
      : [
        Row(.outgoing, .confirmed, 0, AssetID.xor, "64.2", 120),
        Row(.incoming, .confirmed, 1, AssetID.xor, "10000", 200),
      ]
    return rows.enumerated().map { index, row in
      let seed = page * 10 + index + 1
      return ActivityItem(
        id: "sample-\(seed)", direction: row.direction, status: row.status,
        counterparty: people[row.person], assetID: row.asset, amount: amount(row.amount),
        transactionHash: String(repeating: String(format: "%02x", seed * 7), count: 32),
        blockHeight: row.status == .pending ? nil : height - UInt64(row.hoursAgo * 1800),
        date: .now.addingTimeInterval(-row.hoursAgo * 3600)
      )
    }
  }

  static let staking = StakingOverview(
    lane: 0,
    validators: [
      Validator(
        id: people[0], peerID: "ea0130A1", status: .active, totalStake: amount("1840200"),
        selfStake: amount("250000"), commissionBasisPoints: 500, activationHeight: 1, isOpen: true
      ),
      Validator(
        id: people[1], peerID: "ea0130B2", status: .active, totalStake: amount("920450.5"),
        selfStake: amount("100000"), commissionBasisPoints: 250, activationHeight: 9_000, isOpen: true
      ),
      Validator(
        id: people[2], peerID: "ea0130C3", status: .exiting, totalStake: amount("12000"),
        selfStake: amount("12000"), commissionBasisPoints: nil, activationHeight: 40_000, isOpen: false
      ),
    ],
    positions: [
      StakePosition(
        validatorID: people[0], bonded: amount("1500"),
        unbonds: [
          .init(
            id: "unbond-1", amount: amount("200"), releasesAt: .now.addingTimeInterval(-3600),
            releasesAtBlock: height - 100
          ),
          .init(
            id: "unbond-2", amount: amount("75"), releasesAt: .now.addingTimeInterval(86_400 * 6),
            releasesAtBlock: height + 250_000
          ),
        ]
      )
    ],
    rewards: amount("14.8203")
  )

  static let subscriptions: SubscriptionOverview = {
    let news = SubscriptionPlan(
      id: "morning-news", provider: people[1], price: amount("12"), assetID: AssetID.xor,
      period: 30 * 86_400
    )
    let storage = SubscriptionPlan(
      id: "photo-storage", provider: people[2], price: amount("3.5"), assetID: AssetID.xor,
      period: 30 * 86_400
    )
    let power = SubscriptionPlan(
      id: "city-electricity", provider: people[0], price: nil, assetID: AssetID.xor,
      period: 30 * 86_400
    )
    return SubscriptionOverview(
      subscriptions: [
        Subscription(
          id: "sub-news", plan: news, status: .active, nextCharge: .now.addingTimeInterval(86_400 * 9),
          endsAfterPeriod: false
        ),
        Subscription(
          id: "sub-storage", plan: storage, status: .paused, nextCharge: nil, endsAfterPeriod: false
        ),
      ],
      plans: [news, storage, power]
    )
  }()

  static func parliament(isCitizen: Bool) -> ParliamentOverview {
    let rules = BallotRules(
      action: isCitizen ? .cast : nil, refusal: isCitizen ? nil : "CITIZENSHIP_REQUIRED",
      minimumAmount: amount("150"), minimumBlocks: 3600, maximumBlocks: 21_600, assetID: AssetID.xor
    )
    let raise = BallotRules(
      action: .raise, refusal: nil, minimumAmount: amount("150"), minimumBlocks: 3600,
      assetID: AssetID.xor
    )
    return ParliamentOverview(
      clock: LedgerClock(height: height, time: .now, blockTime: 2),
      citizenship: Citizenship(
        isCitizen: isCitizen, bonded: isCitizen ? amount("10000") : nil,
        requiredBond: amount("10000"), bondAssetID: AssetID.xor, canLeave: isCitizen
      ),
      questions: QuestionRules(
        refusal: isCitizen ? nil : .citizensOnly, earliestStart: height + 2,
        latestStart: height + 302_400, minimumBlocks: 300, maximumBlocks: 604_800
      ),
      referenda: [
        Referendum(
          id: "park-lights-1f2e3d4c5b6a", title: "Keep the park lights on",
          question: "Should the network fund pay to keep the lights in the river park on until midnight?",
          status: .open, startHeight: 1_040_000, endHeight: 1_091_200,
          tally: Tally(
            approve: amount("48200"), reject: amount("12750"), abstain: amount("900"), ballots: 61
          ),
          isApproved: nil, ownBallot: nil, rules: rules
        ),
        Referendum(
          id: "library-hours-0a1b2c3d4e5f", title: "Longer library hours",
          question: "Should the library stay open on Sundays?", status: .open, startHeight: 1_039_000,
          endHeight: 1_060_000,
          tally: Tally(
            approve: amount("30100"), reject: amount("4100"), abstain: amount("0"), ballots: 35
          ),
          isApproved: nil,
          ownBallot: isCitizen ? Ballot(choice: .aye, amount: amount("300"), blocks: 3600) : nil,
          rules: isCitizen ? raise : rules
        ),
        Referendum(
          id: "festival-6f5e4d3c2b1a", title: "Spring festival budget",
          question: "Should 20,000 XOR be set aside for the spring festival?", status: .closed,
          startHeight: 1_010_000, endHeight: 1_030_000,
          tally: Tally(
            approve: amount("81000"), reject: amount("9400"), abstain: amount("1200"), ballots: 118
          ),
          isApproved: true, ownBallot: nil, rules: nil
        ),
      ],
      duties: isCitizen
        ? [
          Duty(
            kind: .invitation, attemptID: String(repeating: "3c", count: 32),
            proposalKind: "RUNTIME_UPGRADE", body: "agenda-council",
            electionAttemptID: String(repeating: "4d", count: 32), deadline: 1_052_000
          )
        ] : []
    )
  }

  static func courts(for accountID: String) -> CourtOverview {
    func escrow(
      _ seed: Int, _ status: Escrow.Status, seller: String, buyer: String?, _ quantity: String,
      _ role: Escrow.Role?, _ actions: [Escrow.Action], ruling: Escrow.Ruling? = nil
    ) -> Escrow {
      Escrow(
        id: HashLiteral.literal(hex: String(repeating: String(format: "%02x", seed), count: 32))!,
        status: status, seller: seller, buyer: buyer, assetID: AssetID.xor, amount: amount(quantity),
        createdAt: .now.addingTimeInterval(-Double(seed) * 5000), role: role, actions: actions,
        ruling: ruling
      )
    }
    return CourtOverview(
      escrows: [
        escrow(11, .paymentSent, seller: accountID, buyer: people[1], "420", .seller, [.release, .dispute]),
        escrow(23, .open, seller: people[2], buyer: nil, "75.5", nil, [.accept]),
        escrow(
          35, .resolved, seller: people[0], buyer: accountID, "300", .buyer, [],
          ruling: .init(buyerAmount: amount("200"), sellerAmount: amount("100"))
        ),
      ],
      docket: [escrow(47, .disputed, seller: people[0], buyer: people[1], "960", nil, [.rule])]
    )
  }
}

extension SampleData {
  static let network = NetworkOverview(
    height: height, finalizedHeight: height - 2, blockTime: 2.1,
    counts: .init(
      accounts: 18_204, assets: 312, domains: 27, peers: 21, accepted: 904_112, rejected: 1_380
    ),
    xorHolders: 9_841, xorSupply: amount("120500300.25"),
    lanes: [.init(id: 0, name: "nexus", isPublic: true)]
  )

  static let lease = LeasePool(
    id: "pool-1", status: .active, members: 3, baseFee: AssetAmount(AssetID.xor, amount("45")),
    endsAt: .now.addingTimeInterval(72_000), isMember: false
  )

  static let vpn = VPNOverview(
    isAvailable: true, relay: "relay.example", exitClasses: ["standard", "low-latency", "high-security"],
    lease: 3600, dnsServers: ["192.0.2.53"],
    receipts: [
      .init(
        id: "vpn-1", connectedAt: .now.addingTimeInterval(-90_000), duration: 2400,
        bytesIn: 184_000_000, bytesOut: 22_400_000
      )
    ]
  )

  static let bridge = BridgeOverview(
    routes: [
      .init(id: "taira-tron-xor", source: "TAIRA", destination: "TRON"),
      .init(id: "taira-bsc-xor", source: "TAIRA", destination: "BSC"),
      .init(id: "solana-taira-xor", source: "Solana", destination: "TAIRA"),
    ],
    messages: [
      .init(id: String(repeating: "9d", count: 32), height: 1_048_100),
      .init(id: String(repeating: "7b", count: 32), height: 1_047_022),
    ]
  )
}
