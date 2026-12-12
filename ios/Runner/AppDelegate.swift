import Flutter
import UIKit
import UniformTypeIdentifiers

@main
@objc class AppDelegate: FlutterAppDelegate, UIDocumentPickerDelegate {
  private var channel: FlutterMethodChannel?
  private var documentResult: FlutterResult?
  private var exportDirectory: URL?
  private let rulesKey = "forwardingRules"

  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    GeneratedPluginRegistrant.register(with: self)
    let launched = super.application(application, didFinishLaunchingWithOptions: launchOptions)
    if let controller = window?.rootViewController as? FlutterViewController {
      let bridge = FlutterMethodChannel(
        name: "port_forward/ios", binaryMessenger: controller.binaryMessenger
      )
      bridge.setMethodCallHandler { [weak self, weak controller] call, result in
        guard let self, let controller else {
          result(FlutterError(code: "closed", message: "页面已关闭。", details: nil))
          return
        }
        self.handle(call, result: result, controller: controller)
      }
      channel = bridge
    }
    return launched
  }

  private func handle(
    _ call: FlutterMethodCall, result: @escaping FlutterResult, controller: FlutterViewController
  ) {
    switch call.method {
    case "load":
      result(UserDefaults.standard.string(forKey: rulesKey))
    case "store":
      if let value = call.arguments as? String {
        UserDefaults.standard.set(value, forKey: rulesKey)
        result(nil)
      } else {
        result(FlutterError(code: "invalid", message: "规则数据无效。", details: nil))
      }
    case "pickImport", "pickExport":
      guard documentResult == nil else {
        result(FlutterError(code: "busy", message: "请先关闭文件选择器。", details: nil))
        return
      }
      let picker: UIDocumentPickerViewController
      if call.method == "pickExport", let text = call.arguments as? String {
        do {
          let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
          try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
          exportDirectory = directory
          let file = directory.appendingPathComponent("端口转发规则.json")
          try text.write(to: file, atomically: true, encoding: .utf8)
          picker = UIDocumentPickerViewController(forExporting: [file], asCopy: true)
        } catch {
          removeExportDirectory()
          result(FlutterError(code: "file_error", message: "无法创建规则文件。", details: nil))
          return
        }
      } else {
        picker = UIDocumentPickerViewController(forOpeningContentTypes: [.json], asCopy: true)
      }
      picker.delegate = self
      documentResult = result
      controller.present(picker, animated: true)
    default:
      result(FlutterMethodNotImplemented)
    }
  }

  func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
    if exportDirectory != nil {
      completeDocument(true)
      return
    }
    guard let url = urls.first else {
      completeDocument(nil)
      return
    }
    let accessed = url.startAccessingSecurityScopedResource()
    defer { if accessed { url.stopAccessingSecurityScopedResource() } }
    do {
      let size = try url.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0
      guard size <= 1_048_576 else {
        completeDocument(FlutterError(code: "file_error", message: "规则文件须小于 1 MB。", details: nil))
        return
      }
      completeDocument(try String(contentsOf: url, encoding: .utf8))
    } catch {
      completeDocument(FlutterError(code: "file_error", message: "无法读取规则文件。", details: nil))
    }
  }

  func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) {
    completeDocument(nil)
  }

  private func completeDocument(_ value: Any?) {
    let result = documentResult
    documentResult = nil
    removeExportDirectory()
    result?(value)
  }

  private func removeExportDirectory() {
    if let directory = exportDirectory {
      try? FileManager.default.removeItem(at: directory)
      exportDirectory = nil
    }
  }
}
