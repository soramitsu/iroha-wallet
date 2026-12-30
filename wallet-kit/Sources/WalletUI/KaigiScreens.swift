import SwiftUI
import WalletCore
import WalletDesign

/// Starts a meeting or joins one. The call itself is `CallStage`.
struct KaigiScreen: View {
  @Environment(KaigiModel.self) private var kaigi
  @Environment(WalletModel.self) private var model
  @State private var name = ""
  @State private var title = ""
  @State private var isScheduled = false
  @State private var start = Date.now.addingTimeInterval(3600)

  var body: some View {
    Screen(.kaigi) {
      AvailabilityNotice(.createCall)
      if let problem { Notice(problem, tone: .danger) }
      if case .invited(let meeting) = kaigi.phase {
        invitation(meeting).frame(maxWidth: 640)
      } else {
        Columns {
          newMeeting
        } trailing: {
          joinWithLink
        }
      }
    }
  }

  private var problem: String? {
    kaigi.kaigiProblem.map(Wording.kaigi) ?? kaigi.problem.map(Wording.error)
  }

  private var canStart: Bool { model.availability(of: .createCall) == .available }
  private var ownName: String { name.isEmpty ? model.activeWallet?.name ?? "" : name }

  private var nameField: some View {
    Field(t("Your name")) {
      TextField(model.activeWallet?.name ?? "", text: $name)
        .textFieldStyle(.plain)
        .textContentType(.name)
    }
  }

  private var newMeeting: some View {
    Panel(
      t("Meet with anyone"),
      detail: t("Start a video call and share the link. Your guest joins with one click.")
    ) {
      nameField
      MoreDetails(t("Meeting options")) {
        VStack(alignment: .leading, spacing: 16) {
          Field(t("Meeting title")) {
            TextField(t("Optional"), text: $title).textFieldStyle(.plain)
          }
          Toggle(t("Schedule for later"), isOn: $isScheduled)
            .type(WalletType.body, WalletColor.textStrong)
          if isScheduled {
            DatePicker(t("Scheduled start"), selection: $start, in: Date.now...)
              .type(WalletType.body, WalletColor.textStrong)
          }
        }
      }
      Button {
        Task {
          guard let context = model.context else { return }
          await kaigi.start(as: ownName, title: title, startsAt: isScheduled ? start : nil, context)
        }
      } label: {
        ButtonLabel(t("New meeting"), icon: .camera)
      }
      .buttonStyle(PrimaryButtonStyle(fills: true))
      .disabled(!canStart)
      Text(t("The meeting is written to the network, so it costs the network fee. Your name and the call stay between you and your guest."))
        .type(WalletType.body.with(size: 13), WalletColor.textMuted)
        .fixedSize(horizontal: false, vertical: true)
    }
  }

  private var joinWithLink: some View {
    @Bindable var kaigi = kaigi
    return Panel(t("Join with an invite link")) {
      Field(t("Invite link")) {
        TextField("iroha://kaigi/join?…", text: $kaigi.link)
          .textFieldStyle(.plain)
          .autocorrectionDisabled()
          #if os(iOS)
            .textInputAutocapitalization(.never)
            .keyboardType(.URL)
          #endif
      }
      Button {
        Task { if let context = model.context { await kaigi.open(context) } }
      } label: {
        ButtonLabel(t("Join"), isBusy: kaigi.phase == .opening)
      }
      .buttonStyle(SecondaryButtonStyle(fills: true))
      .disabled(kaigi.link.isEmpty || kaigi.phase == .opening || model.context == nil)
    }
  }

  private func invitation(_ meeting: KaigiMeeting) -> some View {
    Panel(t("Ready to join?")) {
      VStack(alignment: .leading, spacing: 4) {
        Text(meeting.title ?? t("Untitled meeting"))
          .type(WalletType.title.with(size: 22), WalletColor.textStrong)
        Text(t("Hosted by {name}", ["name": meeting.hostName]))
          .type(WalletType.body, WalletColor.textMuted)
      }
      AccountLabel(accountID: meeting.hostID, name: t("Host wallet"))
      FactList(
        [Fact(t("Meeting code"), meeting.invite.code, isCode: true)]
          + (meeting.startsAt.map { [Fact(t("Scheduled start"), Wording.date($0))] } ?? [])
          + [Fact(t("Expires"), Wording.date(meeting.expiresAt))]
      )
      nameField
      Button {
        Task { if let context = model.context { await kaigi.join(as: ownName, context) } }
      } label: {
        ButtonLabel(t("Join now"), icon: .camera)
      }
      .buttonStyle(PrimaryButtonStyle(fills: true))
      .disabled(!canStart)
      Button(t("Cancel")) { kaigi.close() }.buttonStyle(SecondaryButtonStyle(fills: true))
    }
  }
}

/// The call covers the whole window, so it cannot be lost behind another screen.
struct CallStage: View {
  @Environment(KaigiModel.self) private var kaigi
  @Environment(WalletModel.self) private var model

  var body: some View {
    VStack(spacing: 0) {
      header
      ZStack {
        if let engine = kaigi.engine as? KaigiWebMedia {
          CallPicture(engine: engine, isShown: kaigi.media.remoteVideo || kaigi.media.camera)
        }
        content
      }
      .frame(maxWidth: .infinity, maxHeight: .infinity)
      .padding(.horizontal, 16)
      controls
    }
    .background { Rectangle().fill(WalletColor.background).ignoresSafeArea() }
    .environment(\.colorScheme, .dark)
    .accessibilityAddTraits(.isModal)
  }

  // MARK: Header

  private var header: some View {
    HStack(alignment: .firstTextBaseline, spacing: 12) {
      VStack(alignment: .leading, spacing: 6) {
        if model.service.isSample { Pill(t("Sample data"), tone: .warning) }
        Text(t("Kaigi")).type(WalletType.title.with(size: 22), WalletColor.textStrong)
      }
      Spacer()
      if let start = kaigi.connectedAt {
        Text(start, style: .timer)
          .type(WalletType.strong, WalletColor.textMuted)
          .monospacedDigit()
      }
      Pill(status, tone: tone)
    }
    .padding(.horizontal, 20)
    .padding(.vertical, 14)
  }

  private var status: String {
    switch (kaigi.phase, kaigi.media.connection) {
    case (.waiting, _): t("Waiting")
    case (.inCall, "connected"): t("Connected")
    case (.inCall, "failed"), (.inCall, "closed"): t("Disconnected")
    case (.inCall, "disconnected"): t("Reconnecting…")
    default: t("Connecting…")
    }
  }

  private var tone: Tone {
    switch (kaigi.phase, kaigi.media.connection) {
    case (.inCall, "connected"): .success
    case (.inCall, "failed"), (.inCall, "closed"): .danger
    default: .neutral
    }
  }

  // MARK: Middle

  @ViewBuilder private var content: some View {
    switch kaigi.phase {
    case .starting(let isHost):
      message(
        isHost ? t("Setting up your meeting") : t("Joining meeting…"),
        isHost
          ? t("Creating a secure meeting link on the network…")
          : t("Sending your reply to the host…"),
        isBusy: true
      )
    case .waiting(let invite): invitation(invite)
    case .inCall(let name): conversation(with: name)
    default: EmptyView()
    }
  }

  private func message(_ title: String?, _ text: String, isBusy: Bool = false) -> some View {
    VStack(spacing: 14) {
      if isBusy { ProgressView() }
      if let title {
        Text(title).type(WalletType.title.with(size: 24), WalletColor.textStrong)
          .accessibilityAddTraits(.isHeader)
      }
      Text(text).type(WalletType.body, WalletColor.text)
    }
    .multilineTextAlignment(.center)
    .frame(maxWidth: 420)
    .padding(20)
    .accessibilityElement(children: .combine)
  }

  private func invitation(_ invite: KaigiInvite) -> some View {
    ScrollView {
      Panel(
        t("Your meeting is ready"),
        detail: t("Share this link with your guest. They connect automatically while you keep Kaigi open.")
      ) {
        Text(invite.link)
          .font(.system(.callout, design: .monospaced))
          .foregroundStyle(WalletColor.textStrong)
          .textSelection(.enabled)
          .fixedSize(horizontal: false, vertical: true)
          .accessibilityLabel(t("Invite link"))
        CopyButton(t("Copy invite link"), invite.link, fills: true)
        ShareLink(item: invite.link) { ButtonLabel(t("Share invite link"), icon: .send) }
          .buttonStyle(PrimaryButtonStyle(fills: true))
        FactList([Fact(t("Meeting code"), invite.code, isCode: true)])
        if !kaigi.isListening {
          Notice(t("The network did not answer. The wallet keeps trying."), tone: .warning)
        }
      }
      .frame(maxWidth: 460)
      .frame(maxWidth: .infinity)
    }
    .scrollBounceBehavior(.basedOnSize)
  }

  private func conversation(with name: String) -> some View {
    VStack(spacing: 18) {
      if !kaigi.media.remoteVideo {
        initials(name)
        switch kaigi.media.connection {
        case "connected":
          Text(name).type(WalletType.title.with(size: 24), WalletColor.textStrong)
        case "failed", "closed":
          message(nil, t("The connection was lost. Leave the meeting and try again."))
        default:
          message(nil, t("Connecting to {name}…", ["name": name]), isBusy: true)
        }
      }
    }
    .frame(maxWidth: .infinity, maxHeight: .infinity)
    .overlay(alignment: .bottomLeading) {
      if kaigi.media.remoteVideo { Pill(name).padding(14) }
    }
    .overlay(alignment: .topTrailing) {
      if !kaigi.media.camera {
        HStack(spacing: 6) {
          if !kaigi.media.microphone { IconView(.micOff, size: 14) }
          Text(t("You")).type(WalletType.label)
        }
        .foregroundStyle(WalletColor.textStrong)
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(WalletColor.surfaceRaised, in: Capsule())
        .padding(12)
      }
    }
  }

  private func initials(_ name: String) -> some View {
    let letters = name.split(separator: " ").prefix(2).compactMap(\.first)
    return Text(String(letters).uppercased())
      .type(WalletType.display.with(size: 44), WalletColor.textStrong)
      .frame(width: 128, height: 128)
      .background(WalletColor.accentSoft, in: Circle())
      .accessibilityHidden(true)
  }

  // MARK: Controls

  private var isStarting: Bool { if case .starting = kaigi.phase { true } else { false } }

  private var controls: some View {
    VStack(spacing: 10) {
      if let problem = kaigi.kaigiProblem { Notice(Wording.kaigi(problem), tone: .danger) }
      HStack(alignment: .top, spacing: 18) {
        Spacer(minLength: 0)
        let media = kaigi.media
        control(
          media.microphone ? .mic : .micOff, media.microphone ? t("Mute") : t("Unmute"),
          isOn: media.microphone
        ) { await kaigi.setMicrophone(!media.microphone) }
        control(
          media.camera ? .camera : .cameraOff, media.camera ? t("Stop video") : t("Start video"),
          isOn: media.camera
        ) { await kaigi.setCamera(!media.camera) }
        #if os(iOS)
          if media.camera {
            control(nil, t("Flip camera"), isOn: false) { await kaigi.flipCamera() }
          }
        #endif
        control(.phone, kaigi.isHosting ? t("End meeting") : t("Leave"), isOn: false, isEnd: true) {
          await kaigi.hangUp()
        }
        Spacer(minLength: 0)
      }
    }
    .padding(.horizontal, 16)
    .padding(.vertical, 16)
    .accessibilityElement(children: .contain)
    .accessibilityLabel(t("Call controls"))
  }

  private func control(
    _ icon: WalletIcon?, _ title: String, isOn: Bool, isEnd: Bool = false,
    _ action: @escaping () async -> Void
  ) -> some View {
    Button { Task { await action() } } label: {
      VStack(spacing: 7) {
        ControlFace(icon: icon, isOn: isOn, isEnd: isEnd)
        Text(title).type(WalletType.label, WalletColor.text)
          .lineLimit(2)
          .multilineTextAlignment(.center)
      }
      .frame(width: 82)
      .contentShape(Rectangle())
    }
    .buttonStyle(.plain)
    // Leaving works at every moment; the devices only once the call has them.
    .disabled(!isEnd && isStarting)
    .opacity(!isEnd && isStarting ? 0.5 : 1)
  }
}

private struct ControlFace: View {
  let icon: WalletIcon?
  let isOn: Bool
  let isEnd: Bool

  var body: some View {
    symbol
      .frame(width: 56, height: 56)
      .background {
        if isEnd {
          Circle().fill(WalletColor.danger)
        } else if isOn {
          Circle().fill(WalletGradient.accent)
        } else {
          Circle().fill(WalletColor.surfaceRaised)
            .overlay { Circle().strokeBorder(WalletColor.border) }
        }
      }
  }

  @ViewBuilder private var symbol: some View {
    let color = isEnd ? WalletColor.background : WalletColor.textStrong
    let style = isOn && !isEnd ? AnyShapeStyle(.white) : AnyShapeStyle(color)
    if let icon {
      // A receiver that lies down ends a call.
      IconView(icon, size: 22).foregroundStyle(style).rotationEffect(.degrees(isEnd ? 135 : 0))
    } else {
      Image(systemName: "camera.rotate").font(.title3).foregroundStyle(style)
    }
  }
}
